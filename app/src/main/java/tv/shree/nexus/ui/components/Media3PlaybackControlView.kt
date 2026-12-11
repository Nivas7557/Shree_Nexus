package tv.shree.nexus.ui.components

import android.app.Activity
import android.media.audiofx.LoudnessEnhancer
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.model.AiEnhanceMode
import java.util.Locale

/**
 * Keeps the Android TV / tablet screen awake automatically while video or Live TV is actively playing,
 * releasing the flag cleanly on pause or exit so screensaver works normally when idle.
 */
@Composable
fun KeepScreenOnEffect(keepOn: Boolean) {
    val context = LocalContext.current
    DisposableEffect(keepOn) {
        val window = (context as? Activity)?.window
        if (keepOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/**
 * Native Android Dialogue / Voice Clarity Boost powered by [LoudnessEnhancer].
 * Zero external audio libraries, safely guarded for TVs/emulators where audiofx is unsupported.
 */
@Composable
fun DialogueBoostEffect(audioSessionId: Int, enabled: Boolean) {
    DisposableEffect(audioSessionId, enabled) {
        var enhancer: LoudnessEnhancer? = null
        if (enabled && audioSessionId > 0) {
            runCatching {
                enhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(700) // +7.0 dB clean vocal clarity lift
                    this.enabled = true
                }
            }
        }
        onDispose {
            runCatching {
                enhancer?.enabled = false
                enhancer?.release()
            }
        }
    }
}

/**
 * Custom Media3 ExoPlayer Playback Control View engineered for Android TV D-Pad & Hybrid Touch:
 * - Smooth spring-animated circular focus states for Rewind, Play/Pause, and Fast-Forward.
 * - Focusable accelerated D-Pad Seekbar with a floating live timestamp preview pill above the thumb.
 * - Dual-mode support: standard VOD timeline OR Live TV Timeshift mode (`-MM:SS behind LIVE` + 1-click `GO LIVE`).
 */
@Composable
fun Media3PlaybackControlView(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    seekStepSec: Int = 10,
    isLiveTimeshift: Boolean = false,
    liveBehindMs: Long = 0L,
    canSeekLive: Boolean = false,
    playPauseFocusRequester: FocusRequester? = null,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onGoLive: (() -> Unit)? = null,
    onUserInteraction: () -> Unit = {},
    trailingControls: (@Composable RowScope.() -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    val isBehindLive = isLiveTimeshift && liveBehindMs > 2_500L
    val internalSeekRequester = remember { FocusRequester() }
    val showSeekBar = !isLiveTimeshift || canSeekLive || isBehindLive

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Seekbar Row (VOD timeline OR Live TV Timeshift rolling buffer timeline)
        val effectiveDuration = if (isLiveTimeshift) {
            durationMs.coerceAtLeast(if (canSeekLive) 1_000L else 0L)
        } else {
            durationMs.coerceAtLeast(0L)
        }
        if (showSeekBar) {
            Media3SeekBar(
                positionMs = positionMs,
                durationMs = effectiveDuration,
                bufferedMs = bufferedMs,
                palette = palette,
                stepSec = seekStepSec,
                isLiveTimeshift = isLiveTimeshift,
                liveBehindMs = liveBehindMs,
                seekBarFocusRequester = internalSeekRequester,
                modifier = Modifier.focusProperties {
                    if (playPauseFocusRequester != null) {
                        down = playPauseFocusRequester
                    }
                },
                onSeekTo = { target ->
                    onUserInteraction()
                    onSeekTo(target)
                },
                onSeekRelative = { delta ->
                    onUserInteraction()
                    onSeekRelative(delta)
                },
                onUserInteraction = onUserInteraction
            )
        }

        // 2. Transport Controls Row (Rewind • Play/Pause • Fast-Forward • Time/LIVE • Optional Trailing Tools)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusSection(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Rewind button
            Box(
                modifier = Modifier
                    .size(metrics.playerControlSize)
                    .cinemaCircleFocusable(
                        accentColor = palette.accent,
                        onFocusStateChanged = { if (it) onUserInteraction() },
                        onClick = {
                            onUserInteraction()
                            onSeekRelative(-seekStepSec * 1_000L)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = "REWIND_10",
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }

            // Primary Hero Play / Pause button
            Box(
                modifier = Modifier
                    .size(metrics.playerControlSize + 8.dp)
                    .then(
                        if (playPauseFocusRequester != null) Modifier.focusRequester(playPauseFocusRequester)
                        else Modifier
                    )
                    .focusProperties {
                        if (showSeekBar) {
                            up = internalSeekRequester
                        }
                    }
                    .cinemaCircleFocusable(
                        accentColor = palette.accent,
                        isActive = true,
                        onFocusStateChanged = { if (it) onUserInteraction() },
                        onClick = {
                            onUserInteraction()
                            onTogglePlayPause()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = if (isPlaying) "PAUSE" else "PLAY",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }

            // Fast-Forward button
            Box(
                modifier = Modifier
                    .size(metrics.playerControlSize)
                    .cinemaCircleFocusable(
                        accentColor = palette.accent,
                        onFocusStateChanged = { if (it) onUserInteraction() },
                        onClick = {
                            onUserInteraction()
                            onSeekRelative(seekStepSec * 1_000L)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = "FORWARD_10",
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }

            // Timestamp / Live Timeshift indicator + 1-click GO LIVE pill
            if (isLiveTimeshift) {
                if (isBehindLive && onGoLive != null) {
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = true,
                                cornerRadius = 10.dp,
                                onFocusStateChanged = { if (it) onUserInteraction() },
                                onClick = {
                                    onUserInteraction()
                                    onGoLive()
                                }
                            )
                            .background(Color(0x38FF5E6C), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF5E6C))
                        )
                        Text(
                            text = "GO LIVE (${formatBehindLive(liveBehindMs)})",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x38FF5E6C))
                            .border(0.75.dp, Color(0x88FF5E6C), RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF5E6C))
                        )
                        Text(
                            text = if (isPlaying) "LIVE" else "PAUSED • TIMESHIFT",
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                val remMs = (durationMs - positionMs).coerceAtLeast(0L)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = formatMediaTime(positionMs),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "/ -${formatMediaTime(remMs)}",
                        color = Color.White.copy(alpha = 0.76f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Optional trailing actions (AI+ drop-up trigger, Audio/Sub, Aspect, etc.)
            if (trailingControls != null) {
                trailingControls()
            }
        }
    }
}

/**
 * Custom Hybrid Touch + Android TV Leanback D-Pad Media3 Scrub Bar featuring:
 * - Three-layer track: translucent rail, high-contrast buffered progress segment with leading cap, and luminous played gradient.
 * - Live scrubbing preview callback ([onPreviewPositionChanged]) so elapsed/remaining labels update at 60fps while dragging.
 * - Press-and-hold D-Pad Left/Right 4-stage acceleration (1x -> 2x -> 4x -> 6x) with floating speed & timestamp pill.
 * - Press OK/Enter while focused on the scrub bar to toggle Play/Pause immediately (standard Leanback TV ergonomics).
 */
@Composable
fun Media3SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    stepSec: Int = 10,
    isLiveTimeshift: Boolean = false,
    liveBehindMs: Long = 0L,
    seekBarFocusRequester: FocusRequester? = null,
    onSeekTo: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onTogglePlayPause: (() -> Unit)? = null,
    onPreviewPositionChanged: ((Long?) -> Unit)? = null,
    onUserInteraction: () -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableIntStateOf(1) }

    // D-Pad hold-to-accelerate tracking (1x -> 2x -> 4x -> 6x)
    var repeatStreak by remember { mutableIntStateOf(0) }
    var activeMultiplier by remember { mutableIntStateOf(1) }
    var lastDpadSeekMs by remember { mutableLongStateOf(0L) }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val progress = if (isDragging) {
        dragFraction
    } else if (isLiveTimeshift && durationMs <= 1L) {
        if (liveBehindMs <= 2_500L) 1f else 0.72f
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val actualProgress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val buffered = (bufferedMs.toFloat() / safeDuration.toFloat()).coerceIn(actualProgress, 1f)
    val bufferedPercent = (buffered * 100f).toInt().coerceIn(0, 100)

    val trackHeight by animateDpAsState(
        targetValue = if (isFocused || isDragging) 8.dp else 4.5.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
        label = "seekTrackHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isFocused || isDragging) 10.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 420f),
        label = "seekThumbRadius"
    )

    val previewPosMs = (progress * safeDuration).toLong()
    val previewDeltaMs = previewPosMs - positionMs
    val previewLabel = if (isLiveTimeshift) {
        val rem = (safeDuration - previewPosMs).coerceAtLeast(0L)
        if (rem <= 2_500L) "LIVE" else formatBehindLive(rem)
    } else {
        val base = formatMediaTime(previewPosMs)
        when {
            isDragging && kotlin.math.abs(previewDeltaMs) >= 1000L -> {
                val sign = if (previewDeltaMs >= 0L) "+" else "-"
                "$base ($sign${formatMediaTime(kotlin.math.abs(previewDeltaMs))})"
            }
            isFocused && activeMultiplier > 1 -> "$base • ${activeMultiplier}×"
            isFocused && bufferedPercent in 1..99 && buffered > progress + 0.02f -> "$base • Buf $bufferedPercent%"
            else -> base
        }
    }

    LaunchedEffect(isDragging, previewPosMs) {
        onPreviewPositionChanged?.invoke(if (isDragging) previewPosMs else null)
    }
    DisposableEffect(Unit) {
        onDispose { onPreviewPositionChanged?.invoke(null) }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Floating live timestamp & delta preview pill hovering above the scrubber thumb while focused or dragging
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(25.dp)
        ) {
            if (isFocused || isDragging) {
                val estimatedPillHalfPx = if (previewLabel.length > 10) 64f else 44f
                val maxPillW = (estimatedPillHalfPx * 2f).toInt()
                val pillOffsetX = ((barWidthPx * progress) - estimatedPillHalfPx)
                    .toInt()
                    .coerceIn(0, (barWidthPx - maxPillW).coerceAtLeast(0))
                Box(
                    modifier = Modifier
                        .offset { IntOffset(pillOffsetX, 0) }
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xEE081317))
                        .border(1.dp, palette.accent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = previewLabel,
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        // Interactive Seek Track (generous 34dp touch hit-target + luminous Leanback D-Pad focus ring)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isFocused) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                .then(
                    if (isFocused) {
                        Modifier.border(
                            width = 1.6.dp,
                            brush = palette.glossyBorderBrush(focused = true, selected = true),
                            shape = RoundedCornerShape(12.dp)
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 10.dp)
                .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                .then(
                    if (seekBarFocusRequester != null) Modifier.focusRequester(seekBarFocusRequester)
                    else Modifier
                )
                .onFocusChanged { state ->
                    isFocused = state.isFocused
                    if (!state.isFocused) {
                        repeatStreak = 0
                        activeMultiplier = 1
                    } else {
                        onUserInteraction()
                    }
                }
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp &&
                        (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
                    ) {
                        repeatStreak = 0
                        activeMultiplier = 1
                        return@onPreviewKeyEvent true
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            onUserInteraction()
                            val now = System.currentTimeMillis()
                            repeatStreak = if (now - lastDpadSeekMs < 420L) (repeatStreak + 1).coerceAtMost(36) else 0
                            lastDpadSeekMs = now
                            val multiplier = when {
                                repeatStreak >= 22 -> 6L
                                repeatStreak >= 12 -> 4L
                                repeatStreak >= 5 -> 2L
                                else -> 1L
                            }
                            activeMultiplier = multiplier.toInt()
                            val deltaMs = stepSec * 1_000L * multiplier * (if (event.key == Key.DirectionLeft) -1L else 1L)
                            onSeekRelative(deltaMs)
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            if (onTogglePlayPause != null) {
                                onUserInteraction()
                                onTogglePlayPause()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onUserInteraction()
                            onSeekTo((frac * safeDuration).toLong())
                        }
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (durationMs > 0L) {
                                isDragging = true
                                dragFraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onUserInteraction()
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (durationMs > 0L) {
                                change.consume()
                                dragFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onUserInteraction()
                            }
                        },
                        onDragEnd = {
                            if (isDragging && durationMs > 0L) {
                                onSeekTo((dragFraction * safeDuration).toLong())
                            }
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackH = trackHeight.toPx()
                val centerY = size.height / 2f
                val corner = CornerRadius(trackH / 2f, trackH / 2f)

                // Layer 1: Unfilled glass rail
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.20f),
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = corner
                )

                // Layer 2: High-contrast buffered progress indicator + subtle leading buffer tick
                val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
                if (bufferedW > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.42f),
                                palette.accent.copy(alpha = 0.45f)
                            ),
                            startX = 0f,
                            endX = bufferedW.coerceAtLeast(1f)
                        ),
                        topLeft = Offset(0f, centerY - trackH / 2f),
                        size = Size(bufferedW, trackH),
                        cornerRadius = corner
                    )
                    if (buffered in 0.01f..0.995f) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.72f),
                            radius = (trackH * 0.42f).coerceAtLeast(2.dp.toPx()),
                            center = Offset(bufferedW, centerY)
                        )
                    }
                }

                // Layer 3: Active played/scrubbed gradient progress track
                val activeW = (size.width * progress).coerceIn(0f, size.width)
                if (activeW > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(palette.accent, palette.secondary)),
                        topLeft = Offset(0f, centerY - trackH / 2f),
                        size = Size(activeW, trackH),
                        cornerRadius = corner
                    )
                }

                // Luminous scrubber thumb + outer halo when focused or dragging
                val thumbR = thumbRadius.toPx()
                val thumbX = activeW.coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR))
                if (isFocused || isDragging) {
                    drawCircle(
                        color = palette.accent.copy(alpha = 0.40f),
                        radius = thumbR * 1.75f,
                        center = Offset(thumbX, centerY)
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = thumbR,
                    center = Offset(thumbX, centerY)
                )
                drawCircle(
                    color = palette.accent,
                    radius = thumbR * 0.45f,
                    center = Offset(thumbX, centerY)
                )
            }
        }
    }
}

/**
 * Instant Drop-Up `AI+` Picture & Voice Enhancement Menu anchored cleanly above the bottom player HUD.
 * Works identically in both Video Player and Live TV — zero extra network data (100% local GPU + AudioFX).
 */
@Composable
fun AiEnhanceDropUpMenu(
    visible: Boolean,
    activeMode: AiEnhanceMode,
    strength: Float,
    splitCompareEnabled: Boolean,
    dialogueBoostEnabled: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onSelectMode: (AiEnhanceMode) -> Unit,
    onSelectStrength: (Float) -> Unit,
    onToggleSplitCompare: () -> Unit,
    onToggleDialogueBoost: () -> Unit,
    onDismiss: () -> Unit
) {
    val firstPresetFocus = remember { FocusRequester() }
    TvAutoFocusEffect(focusRequester = firstPresetFocus, enabled = visible)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.94f),
        exit = fadeOut() + scaleOut(targetScale = 0.94f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 285.dp, max = 335.dp)
                .heightIn(max = 365.dp)
                .tvModalCardContainer(onDismiss = onDismiss)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xEE091418))
                .border(
                    width = 1.25.dp,
                    brush = palette.glossyBorderBrush(focused = true, selected = true),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VectorIcon(
                        type = "SPARKLE",
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Column {
                        Text(
                            text = "AI+ Super-Res Studio",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "On-device GPU • Zero extra data",
                            color = palette.textMuted,
                            fontSize = 9.5.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                }
            }

            // Preset List (Instant 1-click switch!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                AiEnhanceMode.entries.forEachIndexed { idx, mode ->
                    val selected = activeMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstPresetFocus) else Modifier)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = selected,
                                cornerRadius = 10.dp,
                                scaleOnFocus = 1.02f,
                                onClick = { onSelectMode(mode) }
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.label,
                                color = if (selected) palette.accent else Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = mode.subtitle,
                                color = palette.textMuted,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            VectorIcon(
                                type = "CHECK",
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // Strength Selector Row (Low / Balanced / High)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Strength",
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(2.dp))
                listOf(
                    "Low" to 0.65f,
                    "Med" to 1.0f,
                    "High" to 1.35f
                ).forEach { (label, level) ->
                    val isCurrent = kotlin.math.abs(strength - level) < 0.12f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isCurrent,
                                cornerRadius = 8.dp,
                                onClick = { onSelectStrength(level) }
                            )
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isCurrent) palette.accent else Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Quick Feature Toggles: Live Before | After Split Compare + Voice/Dialogue Boost
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = splitCompareEnabled,
                            cornerRadius = 9.dp,
                            onClick = onToggleSplitCompare
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    VectorIcon(
                        type = "SLIDERS",
                        tint = if (splitCompareEnabled) palette.accent else Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (splitCompareEnabled) "Split: ON" else "Before | After",
                        color = if (splitCompareEnabled) palette.accent else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = dialogueBoostEnabled,
                            cornerRadius = 9.dp,
                            onClick = onToggleDialogueBoost
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    VectorIcon(
                        type = "VOLUME",
                        tint = if (dialogueBoostEnabled) palette.accent else Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (dialogueBoostEnabled) "Voice: ON" else "Voice Boost",
                        color = if (dialogueBoostEnabled) palette.accent else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

fun formatMediaTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

fun formatBehindLive(behindMs: Long): String {
    val totalSec = (behindMs.coerceAtLeast(0L) / 1000L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "-%02d:%02d", m, s)
}
