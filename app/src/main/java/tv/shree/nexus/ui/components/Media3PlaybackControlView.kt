package tv.shree.nexus.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.audiofx.LoudnessEnhancer
import android.view.Window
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.shree.nexus.engine.AudioAiEngine
import tv.shree.nexus.engine.NexusFormatters
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AudioEnhanceMode
import java.util.Locale

// Walks the ContextWrapper chain to reliably resolve the host Activity Window even inside themed/dialog wrappers.
private tailrec fun Context.findActivityWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findActivityWindow()
    else -> null
}

/**
 * Keeps the Android TV / tablet screen awake automatically while video or Live TV is actively playing,
 * releasing the flag cleanly on pause or exit so screensaver works normally when idle.
 */
@Composable
fun KeepScreenOnEffect(keepOn: Boolean) {
    val context = LocalContext.current
    DisposableEffect(context, keepOn) {
        val window = context.findActivityWindow()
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
    val tokens = LocalNexusTokens.current
    val isBehindLive = isLiveTimeshift && liveBehindMs > 2_500L
    val internalSeekRequester = remember { FocusRequester() }
    val showSeekBar = !isLiveTimeshift || canSeekLive || isBehindLive

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        // 1. Seekbar Row (VOD timeline OR Live TV Timeshift rolling buffer timeline)
        val effectiveDuration = if (isLiveTimeshift) {
            durationMs.coerceAtLeast(if (canSeekLive) 1_000L else 0L)
        } else {
            durationMs.coerceAtLeast(0L)
        }
        if (showSeekBar) {
            // Wire downFocusRequester directly to the focusable scrub track so D-Pad Down always lands on Play/Pause.
            Media3SeekBar(
                positionMs = positionMs,
                durationMs = effectiveDuration,
                bufferedMs = bufferedMs,
                palette = palette,
                stepSec = seekStepSec,
                isLiveTimeshift = isLiveTimeshift,
                liveBehindMs = liveBehindMs,
                seekBarFocusRequester = internalSeekRequester,
                downFocusRequester = playPauseFocusRequester,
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
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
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
                    modifier = Modifier.size(metrics.iconMd)
                )
            }

            // Primary Hero Play / Pause button
            Box(
                modifier = Modifier
                    .size(metrics.playerControlSize + metrics.gapSm)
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
                    modifier = Modifier.size(metrics.iconLg)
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
                    modifier = Modifier.size(metrics.iconMd)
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
                                cornerRadius = tokens.radiusMd,
                                onFocusStateChanged = { if (it) onUserInteraction() },
                                onClick = {
                                    onUserInteraction()
                                    onGoLive()
                                }
                            )
                            .background(Color(0x38FF5E6C), RoundedCornerShape(tokens.radiusMd))
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.statusDotSize)
                                .clip(CircleShape)
                                .background(Color(0xFFFF5E6C))
                        )
                        Text(
                            text = "GO LIVE (${formatBehindLive(liveBehindMs)})",
                            color = Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.radiusSm))
                            .background(Color(0x38FF5E6C))
                            .border(metrics.hairlineWidth, Color(0x88FF5E6C), RoundedCornerShape(tokens.radiusSm))
                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.statusDotSize)
                                .clip(CircleShape)
                                .background(Color(0xFFFF5E6C))
                        )
                        Text(
                            text = if (isPlaying) "LIVE" else "PAUSED • TIMESHIFT",
                            color = Color.White,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                val remMs = (durationMs - positionMs).coerceAtLeast(0L)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Text(
                        text = formatMediaTime(positionMs),
                        color = Color.White,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.Bold,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "/ -${formatMediaTime(remMs)}",
                        color = Color.White.copy(alpha = 0.76f),
                        fontSize = metrics.bodySp,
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
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onSeekTo: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onTogglePlayPause: (() -> Unit)? = null,
    onPreviewPositionChanged: ((Long?) -> Unit)? = null,
    onUserInteraction: () -> Unit = {}
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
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
        targetValue = if (isFocused || isDragging) metrics.scaledDp(3.8f, 3f, 5f) else metrics.progressBarHeight,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "seekTrackHeight"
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
                .height(metrics.scaledDp(25f, 20f, 30f))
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
                        .clip(RoundedCornerShape(tokens.radiusSm))
                        .background(Color(0xEE081317))
                        .border(metrics.hairlineWidth, palette.accent, RoundedCornerShape(tokens.radiusSm))
                        .padding(horizontal = metrics.gapSm, vertical = tokens.spaceXs * 0.5f)
                ) {
                    Text(
                        text = previewLabel,
                        color = Color.White,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        // Interactive Sleek Cinema Seek Track (dynamic hit-target, zero bulky focus box)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.controlPillHeight)
                .padding(horizontal = metrics.gapSm)
                .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                .then(
                    if (seekBarFocusRequester != null) Modifier.focusRequester(seekBarFocusRequester)
                    else Modifier
                )
                .then(
                    if (upFocusRequester != null || downFocusRequester != null) {
                        // Apply vertical focus links directly on the focusable seek-track Box.
                        Modifier.focusProperties {
                            if (upFocusRequester != null) up = upFocusRequester
                            if (downFocusRequester != null) down = downFocusRequester
                        }
                    } else {
                        Modifier
                    }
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
                .tvDpadAutoNode(
                    consumeHorizontal = false,
                    externalRequester = seekBarFocusRequester
                )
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

                // Layer 1: Hairline glass rail
                drawRoundRect(
                    color = Color.White.copy(alpha = if (isFocused || isDragging) 0.24f else 0.16f),
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = corner
                )

                // Layer 2: Subtle translucent buffered track
                val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
                if (bufferedW > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.34f),
                        topLeft = Offset(0f, centerY - trackH / 2f),
                        size = Size(bufferedW, trackH),
                        cornerRadius = corner
                    )
                }

                // Layer 3: Sleek played gradient line (+ soft luminous aura while focused or dragging)
                val activeW = (size.width * progress).coerceIn(0f, size.width)
                if (activeW > 0f) {
                    if (isFocused || isDragging) {
                        val auraH = trackH + metrics.scaledDp(5f, 3.5f, 7f).toPx()
                        drawRoundRect(
                            color = palette.accent.copy(alpha = 0.26f),
                            topLeft = Offset(0f, centerY - auraH / 2f),
                            size = Size(activeW, auraH),
                            cornerRadius = CornerRadius(auraH / 2f, auraH / 2f)
                        )
                    }
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(palette.accent, palette.secondary)),
                        topLeft = Offset(0f, centerY - trackH / 2f),
                        size = Size(activeW, trackH),
                        cornerRadius = corner
                    )
                }

                // Sleek cinema playhead orb (minimal idle dot, crisp haloed orb when scrubbing/focused)
                val dotR = if (isFocused || isDragging) metrics.scaledDp(6.2f, 4.8f, 8f).toPx() else metrics.scaledDp(4.2f, 3.2f, 5.5f).toPx()
                val thumbX = activeW.coerceIn(dotR, (size.width - dotR).coerceAtLeast(dotR))
                if (isFocused || isDragging) {
                    drawCircle(
                        color = palette.accent.copy(alpha = 0.38f),
                        radius = dotR + metrics.scaledDp(4f, 3f, 6f).toPx(),
                        center = Offset(thumbX, centerY)
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = dotR,
                    center = Offset(thumbX, centerY)
                )
            }
        }
    }
}

/**
 * Instant Drop-Up Video Enhancement Menu anchored cleanly above the bottom player HUD.
 * Top row highlights Off & AI Auto (adaptive per stream resolution), followed by 4 distinct GPU profiles.
 */
@Composable
fun AiEnhanceDropUpMenu(
    visible: Boolean,
    activeMode: AiEnhanceMode,
    strength: Float,
    splitCompareEnabled: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    videoHeight: Int = 0,
    dialogueBoostEnabled: Boolean = false,
    embeddedInPopover: Boolean = false,
    onSelectMode: (AiEnhanceMode) -> Unit,
    onSelectStrength: (Float) -> Unit,
    onToggleSplitCompare: () -> Unit,
    onToggleDialogueBoost: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val topRowModes = remember { listOf(AiEnhanceMode.OFF, AiEnhanceMode.AI_AUTO) }
    val coreModes = remember {
        listOf(
            AiEnhanceMode.CINEMA_HDR,
            AiEnhanceMode.VIVID_OLED,
            AiEnhanceMode.CRISP_4K,
            AiEnhanceMode.NIGHT_CLARITY
        )
    }
    val modeFocusRequesters = remember {
        AiEnhanceMode.entries.associateWith { FocusRequester() }
    }
    val initialModeFocus = modeFocusRequesters[activeMode] ?: modeFocusRequesters.getValue(AiEnhanceMode.OFF)
    TvModalFocusAnchor(focusRequester = initialModeFocus, enabled = visible, keys = arrayOf(visible))
    val resolvedAutoMode = remember(activeMode, videoHeight) {
        resolveAdaptiveAiEnhanceMode(activeMode, videoHeight)
    }
    val headerSubtitle = when {
        activeMode == AiEnhanceMode.AI_AUTO && videoHeight > 0 ->
            "Auto (${videoHeight}p) • Using ${resolvedAutoMode.label}"
        activeMode == AiEnhanceMode.AI_AUTO ->
            "Auto • Active: ${resolvedAutoMode.label}"
        activeMode == AiEnhanceMode.OFF ->
            "Original native video • Tap a mode to enhance"
        else ->
            "On-device GPU • Zero extra data"
    }

    // Reusable inner content so embedded AnchoredRollUpPopover mode avoids double borders and duplicate focus traps.
    val menuBody: @Composable () -> Unit = {
        Column(
            modifier = if (embeddedInPopover) {
                modifier
                    .fillMaxWidth()
                    .padding(metrics.gapMd)
            } else {
                Modifier
                    .widthIn(min = metrics.drawerWidthNarrow, max = metrics.drawerWidthMedium)
                    .heightIn(max = metrics.pctH(0.70f, 260.dp, 420.dp))
                    .tvModalSurface(onDismiss = onDismiss)
                    .clip(RoundedCornerShape(tokens.radiusLg))
                    .background(Color(0xEE091418))
                    .border(
                        width = metrics.scaledDp(1.25f, 1f, 1.6f),
                        brush = palette.glossyBorderBrush(focused = true, selected = true),
                        shape = RoundedCornerShape(tokens.radiusLg)
                    )
                    .padding(metrics.gapMd)
            },
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            // Fixed Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon(
                        type = "SPARKLE",
                        tint = palette.accent,
                        modifier = Modifier.size(metrics.iconSm)
                    )
                    Column {
                        Text(
                            text = "Video Enhancement",
                            color = Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = headerSubtitle,
                            color = if (activeMode == AiEnhanceMode.AI_AUTO) palette.accent else palette.textMuted,
                            fontSize = metrics.captionSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(metrics.controlPillHeight)
                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                }
            }

            // Top Primary Switch Row: Off + AI Auto prominently side-by-side at the top
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                topRowModes.forEach { mode ->
                    val selected = activeMode == mode
                    val modeRequester = modeFocusRequesters.getValue(mode)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(modeRequester)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = selected,
                                cornerRadius = tokens.radiusMd,
                                scaleOnFocus = 1.03f,
                                onClick = {
                                    runCatching { modeRequester.requestFocus() }
                                    onSelectMode(mode)
                                }
                            )
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (mode == AiEnhanceMode.AI_AUTO) {
                            VectorIcon(
                                type = "SPARKLE",
                                tint = if (selected) palette.accent else Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(metrics.iconSm)
                            )
                            Spacer(modifier = Modifier.width(metrics.gapXs))
                        }
                        Text(
                            text = mode.label,
                            color = if (selected) palette.accent else Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        if (selected) {
                            Spacer(modifier = Modifier.width(metrics.gapXs))
                            VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconXs))
                        }
                    }
                }
            }

            // 4 Distinct Curated GPU Profiles
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                coreModes.forEach { mode ->
                    val selected = activeMode == mode
                    val autoPicked = activeMode == AiEnhanceMode.AI_AUTO && resolvedAutoMode == mode
                    val modeRequester = modeFocusRequesters.getValue(mode)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(modeRequester)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = selected,
                                cornerRadius = tokens.radiusMd,
                                scaleOnFocus = 1.03f,
                                onClick = {
                                    runCatching { modeRequester.requestFocus() }
                                    onSelectMode(mode)
                                }
                            )
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) palette.accent else Color.White,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (autoPicked) {
                                    Text(
                                        text = "AUTO",
                                        color = palette.accent,
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(tokens.radiusSm))
                                            .background(palette.accent.copy(alpha = 0.16f))
                                            .padding(horizontal = metrics.gapXs, vertical = tokens.spaceXs * 0.25f)
                                    )
                                }
                            }
                            Text(
                                text = mode.subtitle,
                                color = palette.textMuted,
                                fontSize = metrics.microSp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            VectorIcon(
                                type = "CHECK",
                                tint = palette.accent,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                    }
                }
            }

            // Strength Selector Row (Low / Med / High) + Live Before | After Compare Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    "Low" to 0.65f,
                    "Med" to 1.0f,
                    "High" to 1.22f
                ).forEach { (label, level) ->
                    val isCurrent = kotlin.math.abs(strength - level) < 0.12f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isCurrent,
                                cornerRadius = tokens.radiusSm,
                                onClick = { onSelectStrength(level) }
                            )
                            .padding(vertical = metrics.gapXs),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isCurrent) palette.accent else Color.White,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1.45f)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = splitCompareEnabled,
                            cornerRadius = tokens.radiusSm,
                            onClick = onToggleSplitCompare
                        )
                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    VectorIcon(
                        type = "SLIDERS",
                        tint = if (splitCompareEnabled) palette.accent else Color.White,
                        modifier = Modifier.size(metrics.iconXs)
                    )
                    Spacer(modifier = Modifier.width(metrics.gapXs))
                    Text(
                        text = if (splitCompareEnabled) "Split ON" else "Compare",
                        color = if (splitCompareEnabled) palette.accent else Color.White,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (embeddedInPopover) {
        if (visible) menuBody()
    } else {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + scaleIn(initialScale = 0.94f),
            exit = fadeOut() + scaleOut(targetScale = 0.94f),
            modifier = modifier
        ) {
            menuBody()
        }
    }
}

/**
 * Dedicated Audio Enhancer Drop-Up Menu powered by native speaker-safe AudioEffect DSP
 * (AI Auto live acoustic profiling + Pure Hi-Fi, Cinema Surround, Vocal Clarity, Deep Bass Pro, Night Dynamic + 0..+6 dB Trim).
 */
@Composable
fun AudioEnhancerDropUpMenu(
    visible: Boolean,
    activeMode: AudioEnhanceMode,
    boostDb: Int,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    embeddedInPopover: Boolean = false,
    onSelectMode: (AudioEnhanceMode) -> Unit,
    onSelectBoostDb: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val topRowModes = remember { listOf(AudioEnhanceMode.OFF, AudioEnhanceMode.AUTO) }
    val coreModes = remember {
        listOf(
            AudioEnhanceMode.STUDIO_HIFI,
            AudioEnhanceMode.CINEMA_SURROUND,
            AudioEnhanceMode.VOICE_CLARITY,
            AudioEnhanceMode.CINEMA_BASS,
            AudioEnhanceMode.NIGHT_LOUDNESS
        )
    }
    val modeFocusRequesters = remember {
        AudioEnhanceMode.entries.associateWith { FocusRequester() }
    }
    val initialModeFocus = modeFocusRequesters[activeMode] ?: modeFocusRequesters.getValue(AudioEnhanceMode.OFF)
    TvModalFocusAnchor(focusRequester = initialModeFocus, enabled = visible, keys = arrayOf(visible))
    val aiTelemetry by AudioAiEngine.telemetry.collectAsStateWithLifecycle()
    val resolvedAutoMode = aiTelemetry.resolvedMode
    // Speaker-safe trim increments protected by DynamicsProcessing peak limiter (max +6 dB)
    val boostLevels = remember { listOf(0, 2, 4, 6) }
    val headerSubtitle = when {
        activeMode == AudioEnhanceMode.AUTO -> {
            val tag = if (aiTelemetry.isLiveAnalyzed) "AI Live" else "AI Ready"
            val trimNote = if (aiTelemetry.headroomTrimDb > 0f) " • Limiter Trim" else ""
            "$tag • ${aiTelemetry.sceneLabel} (${resolvedAutoMode.shortLabel})$trimNote"
        }
        boostDb > 0 && activeMode != AudioEnhanceMode.OFF ->
            "Safe Limiter • ${activeMode.shortLabel} +${boostDb} dB"
        boostDb > 0 ->
            "Safe Limiter • +${boostDb} dB"
        activeMode != AudioEnhanceMode.OFF ->
            "${activeMode.shortLabel} • Zero Clipping Limiter"
        else ->
            "Bit-Exact Pass-Through • Zero Speaker Load"
    }

    val menuBody: @Composable () -> Unit = {
        Column(
            modifier = if (embeddedInPopover) {
                modifier
                    .fillMaxWidth()
                    .padding(metrics.gapMd)
            } else {
                Modifier
                    .widthIn(min = metrics.drawerWidthNarrow, max = metrics.drawerWidthMedium)
                    .heightIn(max = metrics.pctH(0.70f, 260.dp, 420.dp))
                    .tvModalSurface(onDismiss = onDismiss)
                    .clip(RoundedCornerShape(tokens.radiusLg))
                    .background(Color(0xEE091418))
                    .border(
                        width = metrics.scaledDp(1.25f, 1f, 1.6f),
                        brush = palette.glossyBorderBrush(focused = true, selected = true),
                        shape = RoundedCornerShape(tokens.radiusLg)
                    )
                    .padding(metrics.gapMd)
            },
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            // Fixed Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon(
                        type = if (activeMode == AudioEnhanceMode.AUTO) "SPARKLE" else "VOLUME",
                        tint = palette.accent,
                        modifier = Modifier.size(metrics.iconSm)
                    )
                    Column {
                        Text(
                            text = "Audio Enhancer",
                            color = Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = headerSubtitle,
                            color = if (activeMode != AudioEnhanceMode.OFF || boostDb > 0) palette.accent else palette.textMuted,
                            fontSize = metrics.captionSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(metrics.controlPillHeight)
                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                }
            }

            // Top Primary Switch Row: Off + AI Auto
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                topRowModes.forEach { mode ->
                    val selected = activeMode == mode
                    val modeRequester = modeFocusRequesters.getValue(mode)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(modeRequester)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = selected,
                                cornerRadius = tokens.radiusMd,
                                scaleOnFocus = 1.03f,
                                onClick = {
                                    runCatching { modeRequester.requestFocus() }
                                    onSelectMode(mode)
                                }
                            )
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (mode == AudioEnhanceMode.AUTO) {
                            VectorIcon(
                                type = "SPARKLE",
                                tint = if (selected) palette.accent else Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(metrics.iconSm)
                            )
                            Spacer(modifier = Modifier.width(metrics.gapXs))
                        }
                        Text(
                            text = mode.label,
                            color = if (selected) palette.accent else Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        if (selected) {
                            Spacer(modifier = Modifier.width(metrics.gapXs))
                            VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconXs))
                        }
                    }
                }
            }

            // 5 Distinct Speaker-Safe Audio DSP Profiles
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                coreModes.forEach { mode ->
                    val selected = activeMode == mode
                    val autoPicked = activeMode == AudioEnhanceMode.AUTO && resolvedAutoMode == mode
                    val modeRequester = modeFocusRequesters.getValue(mode)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(modeRequester)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = selected,
                                cornerRadius = tokens.radiusMd,
                                scaleOnFocus = 1.03f,
                                onClick = {
                                    runCatching { modeRequester.requestFocus() }
                                    onSelectMode(mode)
                                }
                            )
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) palette.accent else Color.White,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (autoPicked) {
                                    Text(
                                        text = "AUTO",
                                        color = palette.accent,
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(tokens.radiusSm))
                                            .background(palette.accent.copy(alpha = 0.16f))
                                            .padding(horizontal = metrics.gapXs, vertical = tokens.spaceXs * 0.25f)
                                    )
                                }
                            }
                            Text(
                                text = mode.subtitle,
                                color = palette.textMuted,
                                fontSize = metrics.microSp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            VectorIcon(
                                type = "CHECK",
                                tint = palette.accent,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                    }
                }
            }

            // Speaker-Safe Volume Boost Gain Selector (0 dB .. +6 dB, protected by peak limiter)
            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                Text(
                    text = "Safe Volume Boost (Limiter Protected)",
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    boostLevels.forEach { db ->
                        val isCurrent = boostDb == db
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isCurrent,
                                    cornerRadius = tokens.radiusSm,
                                    onClick = { onSelectBoostDb(db) }
                                )
                                .padding(vertical = metrics.gapXs),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (db == 0) "0 dB" else "+${db}",
                                color = if (isCurrent) palette.accent else Color.White,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }

    if (embeddedInPopover) {
        if (visible) menuBody()
    } else {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + scaleIn(initialScale = 0.94f),
            exit = fadeOut() + scaleOut(targetScale = 0.94f),
            modifier = modifier
        ) {
            menuBody()
        }
    }
}

// Formats media playback timestamps using the shared NexusFormatters utility.
fun formatMediaTime(ms: Long): String = NexusFormatters.formatDurationMs(ms)

// Formats live timeshift delay behind the live edge as "-MM:SS".
fun formatBehindLive(behindMs: Long): String {
    val totalSec = (behindMs.coerceAtLeast(0L) / 1000L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "-%02d:%02d", m, s)
}
