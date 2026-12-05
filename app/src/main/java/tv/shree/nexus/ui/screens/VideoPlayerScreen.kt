package tv.shree.nexus.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import tv.shree.nexus.model.NexusSettingsState

@Composable
fun VideoPlayerScreen(
    videoUri: String?,
    settings: NexusSettingsState,
    onToggleFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val sampleStream = "https://googleapis.com"
    val targetUri = videoUri ?: sampleStream

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(targetUri)))
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(targetUri) {
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(targetUri)))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                }
            }
        )

        Text(
            text = "Toggle Fullscreen (Hide Sidebar)",
            color = Color.Black,
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .background(settings.accentColor, RoundedCornerShape(8.dp))
                .clickable { onToggleFullscreen() }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
