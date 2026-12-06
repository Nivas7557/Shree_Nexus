package tv.shree.nexus.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import tv.shree.nexus.model.BookmarkedStream
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.VlcPlaybackOverlay

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    activeVideoUri: String?,
    activeVideoTitle: String,
    bookmarkedStreams: List<BookmarkedStream>,
    settings: NexusSettingsState,
    onSelectVideo: (String, String) -> Unit,
    onClearVideo: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    val context = LocalContext.current
    var vlcTab by remember { mutableIntStateOf(0) } // 0 = Folders, 1 = Network Streams, 2 = Cast
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var customStreamUrl by remember { mutableStateOf("") }

    // Scan device videos grouped by folder
    val folderVideos = remember {
        val map = mutableMapOf<String, MutableList<Pair<String, String>>>()
        val projection = arrayOf(MediaStore.Video.Media.TITLE, MediaStore.Video.Media.DATA, MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null, null)?.use { cursor ->
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
            val folderCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val folder = cursor.getString(folderCol) ?: "Internal"
                map.getOrPut(folder) { mutableListOf() }.add(cursor.getString(titleCol) to cursor.getString(dataCol))
            }
        }
        map
    }

    // Active Video Playback Mode (VLC Player)
    if (activeVideoUri != null) {
        var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        var speedIdx by remember { mutableIntStateOf(0) }
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)

        val exoPlayer = remember(activeVideoUri) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(activeVideoUri)))
                prepare()
                playWhenReady = true
            }
        }
        DisposableEffect(activeVideoUri) { onDispose { exoPlayer.release() } }

        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer; useController = false } },
                update = { it.resizeMode = resizeMode }
            )
            VlcPlaybackOverlay(
                player = exoPlayer,
                title = activeVideoTitle,
                accentColor = settings.accentColor,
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
                onBackToLibrary = onClearVideo
            )
        }
        return
    }

    // VLC Library Hub Mode
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🟧 VLC Media Hub", color = Color(0xFFFF5500), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            VlcTabChip("📁 Video Folders", vlcTab == 0) { vlcTab = 0; selectedFolder = null }
            VlcTabChip("🌐 Network Streams (${bookmarkedStreams.size})", vlcTab == 1) { vlcTab = 1 }
            VlcTabChip("📡 Cast", vlcTab == 2) { vlcTab = 2 }
        }

        when (vlcTab) {
            0 -> {
                if (selectedFolder == null) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(folderVideos.keys.toList()) { folder ->
                            Row(
                                modifier = Modifier.fillMaxWidth().focusable().background(Color(0xFF21262D), RoundedCornerShape(10.dp))
                                    .clickable { selectedFolder = folder }.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("📁 $folder", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("${folderVideos[folder]?.size ?: 0} videos", color = Color(0xFFFF5500))
                            }
                        }
                    }
                } else {
                    Text("⬅ Back to Folders ($selectedFolder)", color = Color(0xFFFF5500), modifier = Modifier.clickable { selectedFolder = null })
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(folderVideos[selectedFolder] ?: emptyList()) { (vTitle, vPath) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().focusable().background(Color(0xFF21262D), RoundedCornerShape(8.dp))
                                    .clickable { onSelectVideo("file://$vPath", vTitle) }.padding(12.dp)
                            ) {
                                Text("🎬 $vTitle", color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
            1 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = customStreamUrl, onValueChange = { customStreamUrl = it }, singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(Color(0xFFFF5500)),
                        modifier = Modifier.weight(1f).background(Color(0xFF0D1117), RoundedCornerShape(8.dp)).padding(12.dp)
                    )
                    Text("▶ Stream", color = Color.Black, fontWeight = FontWeight.Bold, modifier = Modifier
                        .background(Color(0xFFFF5500), RoundedCornerShape(8.dp))
                        .clickable { if (customStreamUrl.isNotBlank()) onSelectVideo(customStreamUrl, "Network Stream") }
                        .padding(horizontal = 14.dp, vertical = 10.dp))
                }
                Text("Bookmarked Streams from Browser:", color = Color.LightGray, fontSize = 13.sp)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(bookmarkedStreams) { stream ->
                        Row(
                            modifier = Modifier.fillMaxWidth().focusable().background(Color(0xFF21262D), RoundedCornerShape(8.dp))
                                .clickable { onSelectVideo(stream.url, stream.title) }.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("🌐 ${stream.title}", color = Color.White, fontSize = 13.sp)
                            Text("▶ Play", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            2 -> {
                Column(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF21262D), RoundedCornerShape(12.dp)).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("📡 Wireless Cast & External DLNA", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Open system cast settings or share stream to external TV receivers.", color = Color.Gray, fontSize = 13.sp)
                    Text("Open Android Cast Settings", color = Color.Black, fontWeight = FontWeight.Bold, modifier = Modifier
                            .background(Color(0xFFFF5500), RoundedCornerShape(8.dp))
                            .clickable { context.startActivity(Intent("android.settings.CAST_SETTINGS")) }
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }
    }
}
@Composable
private fun VlcTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) Color.Black else Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .focusable()
            .background(if (selected) Color(0xFFFF5500) else Color(0xFF21262D), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
