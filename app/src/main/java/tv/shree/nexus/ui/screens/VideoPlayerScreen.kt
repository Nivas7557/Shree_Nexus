package tv.shree.nexus.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.NexusColors
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VlcPlaybackOverlay
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.tvFocusable

data class LocalVideoEntry(
    val title: String,
    val uri: String,
    val durationMs: Long
)

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    activeSession: ActiveMediaSession?,
    isFullscreen: Boolean,
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    settings: NexusSettingsState,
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

    // Async folder-wise video scan on IO dispatcher so UI never stutters on TV
    LaunchedEffect(Unit) {
        val scanned = withContext(Dispatchers.IO) {
            val map = linkedMapOf<String, MutableList<LocalVideoEntry>>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.TITLE,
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
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString()).toString()
                        val folder = cursor.getString(bucketCol)?.takeIf { it.isNotBlank() } ?: "Device Videos"
                        val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Video"
                        val dur = cursor.getLong(durCol).coerceAtLeast(0L)
                        map.getOrPut(folder) { mutableListOf() }.add(LocalVideoEntry(title, contentUri, dur))
                    }
                }
            }
            map.toMap()
        }
        folderVideos = scanned
        isScanning = false
    }

    // 1. UNIFIED ACTIVE PLAYBACK SESSION (Normal Pane Mode OR Fullscreen TV Mode)
    if (activeSession != null) {
        var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        var speedIdx by remember { mutableIntStateOf(0) }
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)

        val exoPlayer = remember(activeSession.uri) {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000)

            val headers = activeSession.headers.toMutableMap()
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                headers["User-Agent"] = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
            }
            httpFactory.setDefaultRequestProperties(headers)

            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

            ExoPlayer.Builder(context)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
                .apply {
                    setMediaItem(MediaItem.fromUri(Uri.parse(activeSession.uri)))
                    prepare()
                    if (activeSession.resumePositionMs > 3000L) {
                        seekTo(activeSession.resumePositionMs)
                    }
                    playWhenReady = true
                }
        }

        // Periodically save playback progress for Continue Watching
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

        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        keepScreenOn = true
                    }
                },
                update = { view ->
                    view.resizeMode = resizeMode
                }
            )
            VlcPlaybackOverlay(
                player = exoPlayer,
                title = activeSession.title,
                accentColor = settings.accentColor,
                isFullscreen = isFullscreen,
                aspectLabel = when (resizeMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                    else -> "Fit"
                },
                speedLabel = "${speeds[speedIdx]}x",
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
                onBackToLibrary = onExitPlayback
            )
        }
        return
    }

    // 2. VIDEO PLAYER LIBRARY HUB WITH INNER ROLLING-BANNER SUB-MENU
    Row(modifier = Modifier.fillMaxSize()) {
        // Inner Sub-Menu Rail (Icons expand with rolling banner text to the right on focus/selection)
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .background(NexusColors.BgRoot)
                .padding(horizontal = 10.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "PLAYER",
                color = settings.accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            )
            VideoSubSection.entries.forEach { section ->
                val countBadge = when (section) {
                    VideoSubSection.LOCAL_VIDEOS -> folderVideos.values.sumOf { it.size }
                    VideoSubSection.SAVED_STREAMS -> savedStreams.size
                    VideoSubSection.RECENT -> watchHistory.size
                    VideoSubSection.CAST_URL -> 0
                }
                RollingSubMenuIcon(
                    section = section,
                    isSelected = activeSubSection == section,
                    count = countBadge,
                    accentColor = settings.accentColor,
                    onSelect = {
                        activeSubSection = section
                        if (section == VideoSubSection.LOCAL_VIDEOS) selectedFolder = null
                    }
                )
            }
        }

        // Right Content Area for Selected Sub-Section
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = activeSubSection.label,
                    color = NexusColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) {
                    Row(
                        modifier = Modifier
                            .tvFocusable(accentColor = settings.accentColor, cornerRadius = 8.dp) {
                                selectedFolder = null
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("BACK", settings.accentColor, Modifier.size(14.dp))
                        Text("All Folders", color = settings.accentColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            when (activeSubSection) {
                VideoSubSection.LOCAL_VIDEOS -> {
                    if (isScanning) {
                        EmptyHubCard("Scanning device & USB video folders...", "Please wait a moment.")
                    } else if (folderVideos.isEmpty()) {
                        EmptyHubCard(
                            "No local videos found yet",
                            "Grant storage access in File Manager or connect a USB drive with video files."
                        )
                    } else if (selectedFolder == null) {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(folderVideos.keys.toList()) { folder ->
                                val count = folderVideos[folder]?.size ?: 0
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusable(accentColor = settings.accentColor, cornerRadius = 10.dp) {
                                            selectedFolder = folder
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        VectorIcon("FOLDER", settings.accentColor, Modifier.size(22.dp))
                                        Text(folder, color = NexusColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text("$count videos", color = settings.accentColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    } else {
                        val list = folderVideos[selectedFolder].orEmpty()
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list) { video ->
                                val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusable(accentColor = settings.accentColor, cornerRadius = 10.dp) {
                                            onPlaySession(
                                                ActiveMediaSession(
                                                    uri = video.uri,
                                                    title = video.title,
                                                    format = "LOCAL",
                                                    resumePositionMs = savedResume
                                                )
                                            )
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        VectorIcon("PLAY", settings.accentColor, Modifier.size(18.dp))
                                        Text(
                                            text = video.title,
                                            color = NexusColors.TextPrimary,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (video.durationMs > 0L) {
                                        Text(formatTime(video.durationMs), color = NexusColors.TextSecondary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                VideoSubSection.SAVED_STREAMS -> {
                    if (savedStreams.isEmpty()) {
                        EmptyHubCard(
                            "No saved browser streams yet",
                            "Open Browser, play any video to trigger the Right-Side Video Sniffer, and tap 'Save Stream'."
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(savedStreams, key = { it.id }) { stream ->
                                val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusable(accentColor = settings.accentColor, cornerRadius = 10.dp) {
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
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = stream.format,
                                        color = Color.Black,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .background(NexusColors.CyanAccent, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stream.title,
                                            color = NexusColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = stream.url,
                                            color = NexusColors.TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvFocusable(accentColor = NexusColors.DangerAccent, cornerRadius = 7.dp) {
                                                onDeleteSavedStream(stream.id)
                                            }
                                            .padding(7.dp)
                                    ) {
                                        VectorIcon("TRASH", NexusColors.DangerAccent, Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                VideoSubSection.RECENT -> {
                    if (watchHistory.isEmpty()) {
                        EmptyHubCard(
                            "No watch history yet",
                            "Videos and streams you watch will appear here so you can resume right where you left off."
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(watchHistory, key = { it.uri }) { item ->
                                val progress = if (item.durationMs > 0L) {
                                    (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusable(accentColor = settings.accentColor, cornerRadius = 10.dp) {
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
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.title,
                                            color = NexusColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "Resume ${formatTime(item.positionMs)}",
                                            color = settings.accentColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        color = settings.accentColor,
                                        trackColor = NexusColors.BgRoot,
                                        modifier = Modifier.fillMaxWidth().height(4.dp)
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
                            .background(NexusColors.BgCard, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Direct Network Stream (HLS / DASH / MP4)",
                            color = NexusColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicTextField(
                                value = customStreamUrl,
                                onValueChange = { customStreamUrl = it },
                                singleLine = true,
                                textStyle = TextStyle(color = NexusColors.TextPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(settings.accentColor),
                                decorationBox = { inner ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(NexusColors.BgRoot, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        if (customStreamUrl.isEmpty()) {
                                            Text("Paste .m3u8 / .mpd / .mp4 stream URL...", color = NexusColors.TextMuted, fontSize = 13.sp)
                                        }
                                        inner()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                modifier = Modifier
                                    .tvFocusable(
                                        accentColor = settings.accentColor,
                                        isSelected = true,
                                        cornerRadius = 8.dp
                                    ) {
                                        if (customStreamUrl.isNotBlank()) {
                                            onPlaySession(
                                                ActiveMediaSession(
                                                    uri = customStreamUrl.trim(),
                                                    title = "Direct Stream",
                                                    format = "STREAM"
                                                )
                                            )
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VectorIcon("PLAY", settings.accentColor, Modifier.size(14.dp))
                                Text("Play", color = NexusColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Wireless Cast & TV Receiver",
                            color = NexusColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Open Android TV Cast settings to mirror or receive wireless video streams from your phone.",
                            color = NexusColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier
                                .tvFocusable(accentColor = settings.accentColor, cornerRadius = 8.dp) {
                                    runCatching {
                                        context.startActivity(Intent("android.settings.CAST_SETTINGS"))
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VectorIcon("CAST", settings.accentColor, Modifier.size(16.dp))
                            Text("Open TV Cast Settings", color = NexusColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Signature Rolling-Banner Sub-Menu Icon:
 * Compact icon rail by default; smoothly rolls text out to the right when focused or selected.
 */
@Composable
private fun RollingSubMenuIcon(
    section: VideoSubSection,
    isSelected: Boolean,
    count: Int,
    accentColor: Color,
    onSelect: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val showRollingLabel = isFocused || isSelected

    Row(
        modifier = Modifier
            .tvFocusable(
                accentColor = accentColor,
                isSelected = isSelected,
                cornerRadius = 10.dp,
                onFocusStateChanged = { isFocused = it },
                onClick = onSelect
            )
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VectorIcon(
            type = section.iconType,
            tint = if (showRollingLabel) accentColor else NexusColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        AnimatedVisibility(
            visible = showRollingLabel,
            enter = expandHorizontally(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
            exit = shrinkHorizontally(animationSpec = tween(180)) + fadeOut(animationSpec = tween(140))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 10.dp)
            ) {
                Text(
                    text = section.label,
                    color = NexusColors.TextPrimary,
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
                            .background(accentColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHubCard(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusColors.BgCard, RoundedCornerShape(12.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, color = NexusColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = NexusColors.TextSecondary, fontSize = 13.sp)
    }
}
