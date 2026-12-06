package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

@Composable
fun VlcPlaybackOverlay(
    player: ExoPlayer,
    title: String,
    accentColor: Color,
    aspectLabel: String,
    speedLabel: String,
    onCycleAspect: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onBackToLibrary: () -> Unit
) {
    var isPlaying by remember { mutableStateOf(true) }
    var currentPos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(1L) }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            currentPos = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(1L)
            delay(500)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // VLC Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xAA000000), RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VlcControlChip("⬅ Library", accentColor) { onBackToLibrary() }
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
            }
            VlcControlChip("⛶ Fullscreen", Color(0xFFFF5500)) { onToggleFullscreen() }
        }

        // VLC Bottom OSD Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xCC0D1117), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(currentPos), color = Color.White, fontSize = 12.sp)
                Slider(
                    value = (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { player.seekTo((it * duration).toLong()) },
                    colors = SliderDefaults.colors(thumbColor = Color(0xFFFF5500), activeTrackColor = Color(0xFFFF5500)),
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                Text(formatTime(duration), color = Color.White, fontSize = 12.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VlcControlChip("⏪ -10s", Color.White) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }
                VlcControlChip(if (isPlaying) "⏸ Pause" else "▶ Play", Color(0xFFFF5500)) {
                    if (player.isPlaying) player.pause() else player.play()
                }
                VlcControlChip("⏩ +10s", Color.White) { player.seekTo(player.currentPosition + 10_000) }
                VlcControlChip("📐 $aspectLabel", accentColor) { onCycleAspect() }
                VlcControlChip("⚡ $speedLabel", accentColor) { onCycleSpeed() }
            }
        }
    }
}

@Composable
private fun VlcControlChip(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text = text,
        color = Color.Black,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .focusable()
            .background(color, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

private fun formatTime(ms: Long): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}
