package tv.shree.nexus.ui.components

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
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

// Active floating track-selector mode inside fullscreen cinema overlay
private enum class TrackPickerMode { NONE, AUDIO, SUBTITLE }

// Represents one selectable audio or subtitle track reported by ExoPlayer
private data class SelectableTrack(
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

/**
 * Cinema-Grade Minimal Top + Full Bottom Deck Playback Overlay:
 * - Fullscreen Top: STRICTLY Back button + File Name only! Zero extra top clutter.
 * - Fullscreen Bottom: Ultra-slim 3.dp glowing seekbar + Complete controls
 *   (Lock, Mute, AI+ Quality Enhance On/Off, Speed, -10s, Play/Pause, +10s, Stop, Audio, CC, Aspect, Exit).
 * - Normal Mode (Pane): Clean minimal 4 controls (Back, Play/Pause, Stop, Fullscreen).
 */
@OptIn(UnstableApi::class)
@Composable
fun VlcPlaybackOverlay(
    player: ExoPlayer,
    title: String,
    palette: NexusPalette,
    isFullscreen: Boolean,
    aiEnhanceEnabled: Boolean,
    aspectLabel: String,
    speedLabel: String,
    onToggleAiEnhance: () -> Unit,
    onCycleAspect: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onStopAndExit: () -> Unit,
    onBackToLibrary: () -> Unit,
    onOsdVisibilityChanged: (Boolean) -> Unit
) {
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var currentPos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(1L) }
    var osdVisible by remember(isFullscreen) { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var hudToast by remember { mutableStateOf<String?>(null) }
    var trackPickerMode by remember { mutableStateOf(TrackPickerMode.NONE) }

    // Notify parent player when OSD visibility changes so subtitles automatically lift above controls
    LaunchedEffect(osdVisible, isFullscreen) {
        onOsdVisibilityChanged(if (isFullscreen) osdVisible else true)
    }

    // Show controls and reset the 3.6-second auto-hide countdown timer
    fun touchOsd() {
        osdVisible = true
        lastInteractionMs = System.currentTimeMillis()
    }

    // Poll ExoPlayer playback state & timeline position smoothly every 320ms
    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            isBuffering = player.playbackState == Player.STATE_BUFFERING
            currentPos = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(1L)
            delay(320)
        }
    }

    // Auto-hide fullscreen OSD after 3.6 seconds of inactivity while playing
    LaunchedEffect(isFullscreen, osdVisible, lastInteractionMs, isPlaying, trackPickerMode) {
        if (isFullscreen && osdVisible && isPlaying && trackPickerMode == TrackPickerMode.NONE) {
            delay(3600)
            if (System.currentTimeMillis() - lastInteractionMs >= 3500) {
                osdVisible = false
            }
        }
    }

    // Auto-dismiss transient center HUD toast (seek / AI+ status) after 1.3s
    LaunchedEffect(hudToast) {
        if (hudToast != null) {
            delay(1300)
            hudToast = null
        }
    }

    // Extract all supported audio or subtitle tracks from the current ExoPlayer MediaItem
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

    // Apply user-chosen audio or subtitle track override directly to ExoPlayer
    fun selectTrack(trackType: Int, groupIndex: Int, trackIndex: Int) {
        val targetGroup = player.currentTracks.groups.getOrNull(groupIndex) ?: return
        val params = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, trackIndex))
            .build()
        player.trackSelectionParameters = params
        trackPickerMode = TrackPickerMode.NONE
        touchOsd()
    }

    // Turn off all subtitle rendering in ExoPlayer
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
                            hudToast = "-10s  •  ${formatTime(target)}"
                            true
                        }
                        Key.DirectionRight -> {
                            val target = (player.currentPosition + 10_000L).coerceAtMost(duration)
                            player.seekTo(target)
                            hudToast = "+10s  •  ${formatTime(target)}"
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
        // Sleek Center Floating HUD Toast (AI Enhance status / Seek / Buffering)
        if (isBuffering || hudToast != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xA6000000), RoundedCornerShape(24.dp))
                    .border(0.8.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 9.dp)
            ) {
                Text(
                    text = hudToast ?: "Buffering...",
                    color = palette.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!isFullscreen) {
            // NORMAL MODE (Inside Right Pane): Clean top title + slim progress + strictly 4 controls
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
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
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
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
                CinemaSeekBar(
                    progress = (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                    accentColor = palette.accent,
                    onSeekFraction = { frac -> player.seekTo((frac * duration).toLong()) }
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
            // FULLSCREEN CINEMA MODE:
            // Top = STRICTLY Back + File Name ONLY!
            // Bottom = Ultra-slim Seekbar + Complete Organized Controls!
            AnimatedVisibility(
                visible = osdVisible,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(220)),
                modifier = Modifier.fillMaxSize()
            ) {
                if (isLocked) {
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
                            VectorIcon("LOCK", palette.accent, Modifier.size(17.dp))
                            Text("Unlock Screen", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // TOP BAR: STRICTLY Back Button + File Name ONLY
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // BOTTOM CINEMA DECK: Ultra-Slim Seekbar + All Controls Below
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color(0x99000000), Color(0xDC000000))
                                    )
                                )
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Row 1: Ultra-Slim Glowing Cinema Seekbar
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
                                CinemaSeekBar(
                                    progress = (currentPos.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                                    accentColor = palette.accent,
                                    modifier = Modifier.weight(1f),
                                    onSeekFraction = { frac ->
                                        touchOsd()
                                        player.seekTo((frac * duration).toLong())
                                    }
                                )
                                Text(
                                    text = "-${formatTime((duration - currentPos).coerceAtLeast(0L))}",
                                    color = Color(0xCCFFFFFF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            // Row 2: Complete Organized Bottom Control Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                // Left Cluster: Lock, Mute, AI+ Quality Enhance, Speed
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircleIconControl("LOCK", palette.accent, false) {
                                        isLocked = true
                                        touchOsd()
                                    }
                                    CircleIconControl(if (isMuted) "MUTE" else "VOLUME", palette.accent, isMuted) {
                                        touchOsd()
                                        isMuted = !isMuted
                                        player.volume = if (isMuted) 0f else 1f
                                    }
                                    // AI+ Quality Enhance Toggle Pill (On/Off)
                                    Row(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .cinemaCircleFocusable(palette.accent, isActive = aiEnhanceEnabled) {
                                                touchOsd()
                                                onToggleAiEnhance()
                                                hudToast = if (!aiEnhanceEnabled) {
                                                    "AI+ Enhance ON  •  Vivid Clarity"
                                                } else {
                                                    "AI+ Enhance OFF  •  Original"
                                                }
                                            }
                                            .padding(horizontal = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        VectorIcon(
                                            type = "SPARKLE",
                                            tint = if (aiEnhanceEnabled) palette.accent else Color(0xAAFFFFFF),
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (aiEnhanceEnabled) "AI+ ON" else "AI+ OFF",
                                            color = if (aiEnhanceEnabled) palette.accent else Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    // Playback Speed Pill
                                    Box(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .cinemaCircleFocusable(palette.accent) {
                                                touchOsd()
                                                onCycleSpeed()
                                            }
                                            .padding(horizontal = 11.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(speedLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // Center Cluster: -10s, Large Hollow-Ring Play/Pause, +10s, Stop
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    CircleIconControl("REWIND_10", palette.accent, false, sizeDp = 40) {
                                        touchOsd()
                                        player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                            .cinemaCircleFocusable(palette.accent) {
                                                touchOsd()
                                                if (player.isPlaying) player.pause() else player.play()
                                            }
                                            .border(2.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon(
                                            type = if (isPlaying) "PAUSE" else "PLAY",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }

                                    CircleIconControl("FORWARD_10", palette.accent, false, sizeDp = 40) {
                                        touchOsd()
                                        player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration))
                                    }

                                    CircleIconControl("STOP", palette.danger, false, sizeDp = 36) {
                                        onStopAndExit()
                                    }
                                }

                                // Right Cluster: Audio Tracks, Subtitles (CC), Aspect Ratio, Exit Fullscreen
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircleIconControl(
                                        "AUDIO_TRACK",
                                        palette.accent,
                                        trackPickerMode == TrackPickerMode.AUDIO
                                    ) {
                                        touchOsd()
                                        trackPickerMode = if (trackPickerMode == TrackPickerMode.AUDIO) TrackPickerMode.NONE else TrackPickerMode.AUDIO
                                    }
                                    CircleIconControl(
                                        "SUBTITLES",
                                        palette.accent,
                                        trackPickerMode == TrackPickerMode.SUBTITLE
                                    ) {
                                        touchOsd()
                                        trackPickerMode = if (trackPickerMode == TrackPickerMode.SUBTITLE) TrackPickerMode.NONE else TrackPickerMode.SUBTITLE
                                    }
                                    Box(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .cinemaCircleFocusable(palette.accent) {
                                                touchOsd()
                                                onCycleAspect()
                                            }
                                            .padding(horizontal = 11.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(aspectLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    CircleIconControl("EXIT_FULLSCREEN", palette.accent, false) {
                                        onToggleFullscreen()
                                    }
                                }
                            }
                        }

                        // Floating Track Selector Glass Sheet
                        if (trackPickerMode != TrackPickerMode.NONE) {
                            val isAudio = trackPickerMode == TrackPickerMode.AUDIO
                            val tracks = collectTracks(if (isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT)

                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 24.dp, bottom = 50.dp)
                                    .width(275.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xEB091214))
                                    .border(0.8.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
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
                                        modifier = Modifier.heightIn(max = 210.dp),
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

/**
 * Custom Ultra-Slim 3.5dp Glowing Cinema Seekbar (replaces chunky Material3 Slider).
 */
@Composable
private fun CinemaSeekBar(
    progress: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onSeekFraction: (Float) -> Unit
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .height(22.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeekFraction((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) {
                        onSeekFraction((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val trackH = 3.5.dp.toPx()
            val cy = size.height / 2f
            val thumbX = size.width * clamped

            // Inactive translucent rail
            drawRoundRect(
                color = Color(0x4DFFFFFF),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH, trackH)
            )
            // Active glowing progress bar
            if (thumbX > 0f) {
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(thumbX, trackH),
                    cornerRadius = CornerRadius(trackH, trackH)
                )
            }
            // Subtle outer glow halo + crisp white circular thumb
            drawCircle(
                color = accentColor.copy(alpha = 0.35f),
                radius = 9.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = Color.White,
                radius = 5.5.dp.toPx(),
                center = Offset(thumbX, cy)
            )
        }
    }
}

// Floating circular icon button used in the bottom cinema control deck
@Composable
private fun CircleIconControl(
    icon: String,
    accentColor: Color,
    isActive: Boolean,
    sizeDp: Int = 36,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        VectorIcon(icon, if (isActive) accentColor else Color.White, Modifier.size((sizeDp * 0.46f).dp))
    }
}

// Minimal pill button used in normal right-pane playback mode (Back, Stop, Fullscreen)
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

// Format millisecond duration into MM:SS or HH:MM:SS display string
fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hrs > 0) "%02d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}
