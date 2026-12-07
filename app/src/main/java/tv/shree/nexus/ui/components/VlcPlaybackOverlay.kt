package tv.shree.nexus.ui.components

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

private enum class TrackPickerMode { NONE, AUDIO, SUBTITLE }

private data class SelectableTrack(
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

/**
 * Cinema-Grade Zero-Box Playback Overlay:
 * - Zero opaque rectangles: smooth top/bottom gradient scrims keep video 100% crisp & vivid.
 * - Normal Mode (Pane): Clean minimal 4 floating controls — Back, Play/Pause, Stop, Fullscreen.
 * - Fullscreen Mode (TV): MX/Cinema-inspired controls with HW badge, Audio/CC track selector,
 *   circular frosted pills, Lock Screen, glowing seek bar, elapsed/remaining time, and auto-hide.
 */
@OptIn(UnstableApi::class)
@Composable
fun VlcPlaybackOverlay(
    player: ExoPlayer,
    title: String,
    palette: NexusPalette,
    isFullscreen: Boolean,
    hwAccelEnabled: Boolean,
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
    var isMuted by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var currentPos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(1L) }
    var osdVisible by remember(isFullscreen) { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var seekHudText by remember { mutableStateOf<String?>(null) }
    var trackPickerMode by remember { mutableStateOf(TrackPickerMode.NONE) }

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
            delay(350)
        }
    }

    // Auto-hide OSD cleanly in Fullscreen so 100% untouched video brightness & crispness shines through
    LaunchedEffect(isFullscreen, osdVisible, lastInteractionMs, isPlaying, trackPickerMode) {
        if (isFullscreen && osdVisible && isPlaying && trackPickerMode == TrackPickerMode.NONE) {
            delay(3500)
            if (System.currentTimeMillis() - lastInteractionMs >= 3400) {
                osdVisible = false
            }
        }
    }

    LaunchedEffect(seekHudText) {
        if (seekHudText != null) {
            delay(850)
            seekHudText = null
        }
    }

    fun collectTracks(trackType: Int): List<SelectableTrack> {
        val groups = player.currentTracks.groups
        val out = mutableListOf<SelectableTrack>()
        groups.forEachIndexed { gIdx, group ->
            if (group.type == trackType) {
                for (tIdx in 0 until group.length) {
                    if (group.isTrackSupported(tIdx)) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lang = fmt.language?.uppercase() ?: "UND"
                        val labelPart = fmt.label?.takeIf { it.isNotBlank() }
                        val channels = if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) " • ${fmt.channelCount}ch" else ""
                        val name = if (labelPart != null) "$labelPart ($lang)$channels" else "Track ${out.size + 1} ($lang)$channels"
                        out.add(SelectableTrack(name, gIdx, tIdx, group.isTrackSelected(tIdx)))
                    }
                }
            }
        }
        return out
    }

    fun selectTrack(trackType: Int, groupIndex: Int, trackIndex: Int) {
        val groups = player.currentTracks.groups
        val targetGroup = groups.getOrNull(groupIndex) ?: return
        val params = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, trackIndex))
            .build()
        player.trackSelectionParameters = params
        trackPickerMode = TrackPickerMode.NONE
        touchOsd()
    }

    fun disableSubtitles() {
        val params = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        player.trackSelectionParameters = params
        trackPickerMode = TrackPickerMode.NONE
        touchOsd()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(enabled = isFullscreen && trackPickerMode == TrackPickerMode.NONE) {
                if (osdVisible) osdVisible = false else touchOsd()
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (isFullscreen && isLocked) {
                    touchOsd()
                    return@onPreviewKeyEvent false
                }
                if (isFullscreen && !osdVisible) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                            player.seekTo(target)
                            seekHudText = "-10s  •  ${formatTime(target)}"
                            true
                        }
                        Key.DirectionRight -> {
                            val target = (player.currentPosition + 10_000L).coerceAtMost(duration)
                            player.seekTo(target)
                            seekHudText = "+10s  •  ${formatTime(target)}"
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
        // Minimal Floating Buffering / Seek Pill
        if (isBuffering || seekHudText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0x99000000), RoundedCornerShape(24.dp))
                    .border(0.8.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 9.dp)
            ) {
                Text(
                    text = seekHudText ?: "Buffering...",
                    color = palette.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!isFullscreen) {
            // NORMAL MODE (Inside Right Pane): Zero boxy cards — smooth edge gradients + 4 clean controls ONLY
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xA6000000), Color.Transparent)))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${formatTime(currentPos)} / ${formatTime(duration)}",
                        color = Color(0xCCFFFFFF),
                        fontSize = 11.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LinearProgressIndicator(
                    progress = { (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f) },
                    color = palette.accent,
                    trackColor = Color(0x44FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NormalControlPill("BACK", "Back", palette.accent) { onBackToLibrary() }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .cinemaCircleFocusable(palette.accent, isActive = true) {
                                if (player.isPlaying) player.pause() else player.play()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon(if (isPlaying) "PAUSE" else "PLAY", Color.White, Modifier.size(19.dp))
                    }
                    NormalControlPill("STOP", "Stop", palette.danger) { onStopAndExit() }
                    NormalControlPill("FULLSCREEN", "Fullscreen", palette.accent) { onToggleFullscreen() }
                }
            }
        } else {
            // FULLSCREEN MODE (MX / Cinema Clean Gradient Look)
            AnimatedVisibility(
                visible = osdVisible,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(220)),
                modifier = Modifier.fillMaxSize()
            ) {
                if (isLocked) {
                    // Screen Locked State — Only unlock button on left
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .cinemaCircleFocusable(palette.accent, isActive = true) {
                                    isLocked = false
                                    touchOsd()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VectorIcon("LOCK", palette.accent, Modifier.size(18.dp))
                            Text("Unlock", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Top Gradient Scrim + Title + Hardware/Audio/CC Icons + Circular Quick Pills
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(Brush.verticalGradient(listOf(Color(0xB8000000), Color.Transparent)))
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .cinemaCircleFocusable(palette.accent) { onBackToLibrary() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("BACK", Color.White, Modifier.size(18.dp))
                                    }
                                    Text(
                                        text = title,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Top Right Cinema Utility Icons: HW, Audio Track, CC Subtitles, Normal Pane
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0x55000000))
                                            .border(0.8.dp, palette.accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (hwAccelEnabled) "HW+" else "SW",
                                            color = palette.accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .cinemaCircleFocusable(palette.accent, trackPickerMode == TrackPickerMode.AUDIO) {
                                                touchOsd()
                                                trackPickerMode = if (trackPickerMode == TrackPickerMode.AUDIO) TrackPickerMode.NONE else TrackPickerMode.AUDIO
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("AUDIO_TRACK", Color.White, Modifier.size(18.dp))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .cinemaCircleFocusable(palette.accent, trackPickerMode == TrackPickerMode.SUBTITLE) {
                                                touchOsd()
                                                trackPickerMode = if (trackPickerMode == TrackPickerMode.SUBTITLE) TrackPickerMode.NONE else TrackPickerMode.SUBTITLE
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("SUBTITLES", Color.White, Modifier.size(18.dp))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .cinemaCircleFocusable(palette.accent) { onToggleFullscreen() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("EXIT_FULLSCREEN", Color.White, Modifier.size(18.dp))
                                    }
                                }
                            }

                            // Floating Circular Quick-Action Pills beneath Title (MX Cinema style)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .cinemaCircleFocusable(palette.accent, isMuted) {
                                            touchOsd()
                                            isMuted = !isMuted
                                            player.volume = if (isMuted) 0f else 1f
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon(if (isMuted) "MUTE" else "VOLUME", Color.White, Modifier.size(17.dp))
                                }

                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .cinemaCircleFocusable(palette.accent) {
                                            touchOsd()
                                            onCycleSpeed()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(speedLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }

                                Box(
                                    modifier = Modifier
                                        .height(38.dp)
                                        .cinemaCircleFocusable(palette.accent) {
                                            touchOsd()
                                            onCycleAspect()
                                        }
                                        .padding(horizontal = 13.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(aspectLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        // Bottom Gradient Scrim + Glowing Thin Seekbar + Transport Cluster
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = formatTime(currentPos),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Slider(
                                    value = (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                                    onValueChange = {
                                        touchOsd()
                                        player.seekTo((it * duration).toLong())
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = palette.accent,
                                        inactiveTrackColor = Color(0x4DFFFFFF)
                                    ),
                                    modifier = Modifier.weight(1f).height(24.dp)
                                )
                                Text(
                                    text = "-${formatTime((duration - currentPos).coerceAtLeast(0L))}",
                                    color = Color(0xCCFFFFFF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                // Left: Lock Controls
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .cinemaCircleFocusable(palette.accent) {
                                            isLocked = true
                                            touchOsd()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon("LOCK", Color.White, Modifier.size(18.dp))
                                }

                                // Center: Crisp Cinema Transport Cluster
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(22.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .cinemaCircleFocusable(palette.accent) {
                                                touchOsd()
                                                player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("REWIND_10", Color.White, Modifier.size(20.dp))
                                    }

                                    // Iconic Large Hollow-Ring Play / Pause Circle
                                    Box(
                                        modifier = Modifier
                                            .size(58.dp)
                                            .clip(CircleShape)
                                            .cinemaCircleFocusable(palette.accent, isActive = false) {
                                                touchOsd()
                                                if (player.isPlaying) player.pause() else player.play()
                                            }
                                            .border(2.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon(
                                            type = if (isPlaying) "PAUSE" else "PLAY",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .cinemaCircleFocusable(palette.accent) {
                                                touchOsd()
                                                player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration))
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("FORWARD_10", Color.White, Modifier.size(20.dp))
                                    }
                                }

                                // Right: Stop Playback
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .cinemaCircleFocusable(palette.danger) { onStopAndExit() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon("STOP", Color.White, Modifier.size(16.dp))
                                }
                            }
                        }

                        // Floating Audio / Subtitle Track Selector Glass Panel
                        if (trackPickerMode != TrackPickerMode.NONE) {
                            val isAudio = trackPickerMode == TrackPickerMode.AUDIO
                            val tracks = collectTracks(if (isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT)

                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 24.dp)
                                    .width(270.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xE60A1214))
                                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isAudio) "Audio Tracks" else "Subtitles (CC)",
                                        color = palette.accent,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .cinemaCircleFocusable(palette.accent) { trackPickerMode = TrackPickerMode.NONE },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                                    }
                                }

                                if (!isAudio) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                                disableSubtitles()
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text("Disable Subtitles", color = palette.textSecondary, fontSize = 12.sp)
                                    }
                                }

                                if (tracks.isEmpty()) {
                                    Text(
                                        text = if (isAudio) "Single default audio stream" else "No embedded subtitles found",
                                        color = palette.textMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 220.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(tracks) { tr ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .tvGlassFocusable(
                                                        palette = palette,
                                                        isSelected = tr.isSelected,
                                                        cornerRadius = 9.dp
                                                    ) {
                                                        selectTrack(
                                                            if (isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT,
                                                            tr.groupIndex,
                                                            tr.trackIndex
                                                        )
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = tr.label,
                                                    color = if (tr.isSelected) palette.accent else Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (tr.isSelected) FontWeight.Bold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NormalControlPill(
    icon: String,
    label: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .cinemaCircleFocusable(accentColor) { onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        VectorIcon(icon, Color.White, Modifier.size(14.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hrs > 0) "%02d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}
