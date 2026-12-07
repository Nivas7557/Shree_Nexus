package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

/**
 * Dual-Mode TV Playback Overlay:
 * - Normal Mode (Pane): Clean minimal controls ONLY — Back, Play/Pause, Stop, Fullscreen.
 * - Fullscreen Mode (TV): Full auto-hiding VLC-style OSD with seek, speed, aspect ratio & D-Pad quick seek.
 */
@Composable
fun VlcPlaybackOverlay(
    player: ExoPlayer,
    title: String,
    accentColor: Color,
    isFullscreen: Boolean,
    aspectLabel: String,
    speedLabel: String,
    onCycleAspect: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onStopAndExit: () -> Unit,
    onBackToLibrary: () -> Unit
) {
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var currentPos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(1L) }
    var osdVisible by remember(isFullscreen) { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var seekHudText by remember { mutableStateOf<String?>(null) }

    fun touchOsd() {
        osdVisible = true
        lastInteractionMs = System.currentTimeMillis()
    }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            isBuffering = player.playbackState == Player.STATE_BUFFERING
            currentPos = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(1L)
            delay(400)
        }
    }

    // Auto-hide OSD only in Fullscreen mode while playing
    LaunchedEffect(isFullscreen, osdVisible, lastInteractionMs, isPlaying) {
        if (isFullscreen && osdVisible && isPlaying) {
            delay(3500)
            if (System.currentTimeMillis() - lastInteractionMs >= 3400) {
                osdVisible = false
            }
        }
    }

    LaunchedEffect(seekHudText) {
        if (seekHudText != null) {
            delay(900)
            seekHudText = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (isFullscreen && !osdVisible) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                            player.seekTo(target)
                            seekHudText = "-10s  (${formatTime(target)})"
                            true
                        }
                        Key.DirectionRight -> {
                            val target = (player.currentPosition + 10_000L).coerceAtMost(duration)
                            player.seekTo(target)
                            seekHudText = "+10s  (${formatTime(target)})"
                            true
                        }
                        Key.DirectionCenter, Key.Enter -> {
                            if (player.isPlaying) player.pause() else player.play()
                            touchOsd()
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> {
                            touchOsd()
                            true
                        }
                        else -> false
                    }
                } else {
                    lastInteractionMs = System.currentTimeMillis()
                    false
                }
            }
            .focusable()
    ) {
        // Buffering or Quick-Seek Center HUD
        if (isBuffering || seekHudText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xCC090C11), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = seekHudText ?: "Buffering stream...",
                    color = accentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (!isFullscreen) {
            // NORMAL MODE (Inside Right Pane): Strictly Back, Play/Pause, Stop, Fullscreen
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Slim Top Title Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xAA090C11), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        color = NexusColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${formatTime(currentPos)} / ${formatTime(duration)}",
                        color = NexusColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }

                // Minimal 4-Control Normal Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xCC0D1118), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f) },
                        color = accentColor,
                        trackColor = NexusColors.BgCard,
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerIconButton("BACK", "Back", accentColor) { onBackToLibrary() }
                        PlayerIconButton(
                            icon = if (isPlaying) "PAUSE" else "PLAY",
                            label = if (isPlaying) "Pause" else "Play",
                            accentColor = accentColor,
                            highlighted = true
                        ) {
                            if (player.isPlaying) player.pause() else player.play()
                        }
                        PlayerIconButton("STOP", "Stop", NexusColors.DangerAccent) { onStopAndExit() }
                        PlayerIconButton("FULLSCREEN", "Fullscreen", accentColor) { onToggleFullscreen() }
                    }
                }
            }
        } else {
            // FULLSCREEN MODE (Full TV Cinema): Auto-Hiding Complete VLC Controls
            AnimatedVisibility(
                visible = osdVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Fullscreen Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xBB090C11), RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            PlayerIconButton("BACK", "Library", accentColor) { onBackToLibrary() }
                            Text(
                                text = title,
                                color = NexusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        PlayerIconButton("EXIT_FULLSCREEN", "Normal", accentColor) { onToggleFullscreen() }
                    }

                    // Fullscreen Bottom VLC OSD
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xCC0D1118), RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatTime(currentPos), color = NexusColors.TextPrimary, fontSize = 12.sp)
                            Slider(
                                value = (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                                onValueChange = {
                                    touchOsd()
                                    player.seekTo((it * duration).toLong())
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = accentColor,
                                    activeTrackColor = accentColor,
                                    inactiveTrackColor = NexusColors.BorderSubtle
                                ),
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                            )
                            Text(formatTime(duration), color = NexusColors.TextSecondary, fontSize = 12.sp)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerIconButton("BACK", "-10s", accentColor) {
                                touchOsd()
                                player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                            }
                            PlayerIconButton(
                                icon = if (isPlaying) "PAUSE" else "PLAY",
                                label = if (isPlaying) "Pause" else "Play",
                                accentColor = accentColor,
                                highlighted = true
                            ) {
                                touchOsd()
                                if (player.isPlaying) player.pause() else player.play()
                            }
                            PlayerIconButton("FORWARD", "+10s", accentColor) {
                                touchOsd()
                                player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration))
                            }
                            PlayerIconButton("STOP", "Stop", NexusColors.DangerAccent) { onStopAndExit() }
                            PlayerTextChip("Aspect: $aspectLabel", accentColor) {
                                touchOsd()
                                onCycleAspect()
                            }
                            PlayerTextChip("Speed: $speedLabel", accentColor) {
                                touchOsd()
                                onCycleSpeed()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerIconButton(
    icon: String,
    label: String,
    accentColor: Color,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .tvFocusable(
                accentColor = accentColor,
                isSelected = highlighted,
                cornerRadius = 9.dp,
                normalBg = if (highlighted) accentColor.copy(alpha = 0.22f) else NexusColors.BgCard,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        VectorIcon(
            type = icon,
            tint = if (highlighted) accentColor else NexusColors.TextPrimary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = NexusColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun PlayerTextChip(
    label: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvFocusable(
                accentColor = accentColor,
                cornerRadius = 9.dp,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = NexusColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}
