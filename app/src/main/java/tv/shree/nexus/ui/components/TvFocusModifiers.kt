package tv.shree.nexus.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.model.AppUiStyleMode

// ============================================================================
// SHREENEXUS 60FPS TV INTERACTION & FOCUS VISUAL ENGINE
// ============================================================================
// Architecture rules:
// 1. Strict SINGLE focus node per interactive control (never combine clickable + focusable).
// 2. Phantom-click-proof OK/Enter state machine: KeyDown arms press, long-press fires at
//    480ms and disarms short click, KeyUp triggers onClick ONLY if armed on this same node,
//    and losing focus immediately cancels any armed press or long-press timer.
// 3. Pure GPU transform animations (scaleX, scaleY, translationY) with snappy critically-damped
//    springs (dampingRatio = 0.88f, stiffness = 560f) and ZERO per-frame dynamic shadow-blur
//    re-rasterization so even 32-bit Android TV Mali/PowerVR GPUs stay locked at smooth 60fps.
// ============================================================================

private const val TV_LONG_PRESS_MS = 480L
private const val TV_SPRING_DAMPING = 1.0f
private const val TV_SPRING_STIFFNESS = 380f

/**
 * Process-wide OK/Enter release guard shared by TV cards, modals, and the ShreeSurf
 * virtual pointer overlay. Ensures a Hold-OK long press never leaks its trailing
 * repeat KeyDown or release KeyUp as an accidental click on a newly opened dialog.
 */
object TvOkKeyGuard {
    @Volatile
    private var awaitingReleaseAfterLongPress: Boolean = false

    @Volatile
    private var suppressClickUntilMs: Long = 0L

    // Arm guard when a long-press context dialog opens so trailing KeyUp is swallowed cleanly
    fun markLongPressTriggered() {
        awaitingReleaseAfterLongPress = true
        suppressClickUntilMs = SystemClock.uptimeMillis() + 550L
    }

    // Swallow trailing repeat KeyDown events from an already-fired long press
    fun onOkKeyDown(repeat: Int): Boolean {
        if (awaitingReleaseAfterLongPress) {
            if (repeat > 0) {
                suppressClickUntilMs = SystemClock.uptimeMillis() + 300L
                return true
            }
            awaitingReleaseAfterLongPress = false
            suppressClickUntilMs = 0L
        } else if (repeat == 0) {
            suppressClickUntilMs = 0L
        }
        return false
    }

    // Swallow trailing KeyUp event after long press so the newly focused modal item is not clicked
    fun onOkKeyUp(): Boolean {
        if (awaitingReleaseAfterLongPress) {
            awaitingReleaseAfterLongPress = false
            suppressClickUntilMs = SystemClock.uptimeMillis() + 200L
            return true
        }
        return false
    }

    // Check whether clicks are temporarily suppressed following a long-press handoff
    fun isClickSuppressed(): Boolean {
        return awaitingReleaseAfterLongPress || SystemClock.uptimeMillis() < suppressClickUntilMs
    }
}

// Match all Android TV D-Pad confirm keys uniformly
private fun isTvConfirmKey(key: Key): Boolean =
    key == Key.DirectionCenter ||
        key == Key.Enter ||
        key == Key.NumPadEnter ||
        key == Key.Spacebar

/**
 * Low-level single-node TV Remote + Touch interaction modifier.
 * Guarantees zero duplicate focus nodes, zero phantom click leaks across modal opens,
 * reliable Hold-OK / Menu-key context triggers, and clean focus-state reporting.
 */
fun Modifier.tvInteractive(
    enabled: Boolean = true,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLongClick by rememberUpdatedState(onLongClick)
    val latestOnFocusChanged by rememberUpdatedState(onFocusStateChanged)

    var armedByKeyDown by remember { mutableStateOf(false) }
    var longPressConsumed by remember { mutableStateOf(false) }
    var longPressJob by remember { mutableStateOf<Job?>(null) }

    // Cancel pending timers and disarm confirm state when focus leaves or view disposes
    fun resetKeyPressState() {
        longPressJob?.cancel()
        longPressJob = null
        armedByKeyDown = false
        longPressConsumed = false
    }

    DisposableEffect(Unit) {
        onDispose { resetKeyPressState() }
    }

    val hasLongPress = onLongClick != null

    this
        .tvDpadAutoNode(enabled = enabled)
        .onFocusChanged { state ->
            val focused = state.isFocused
            if (!focused) {
                resetKeyPressState()
            }
            latestOnFocusChanged?.invoke(focused)
        }
        .onPreviewKeyEvent { event ->
            if (!enabled) return@onPreviewKeyEvent false

            // Hardware TV Remote Menu key triggers context actions on focused cards/rows
            if (event.key == Key.Menu && latestOnLongClick != null) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    resetKeyPressState()
                    latestOnLongClick?.invoke()
                    return@onPreviewKeyEvent true
                }
                return@onPreviewKeyEvent event.type == KeyEventType.KeyUp
            }

            if (!isTvConfirmKey(event.key)) return@onPreviewKeyEvent false

            when (event.type) {
                KeyEventType.KeyDown -> {
                    val repeat = event.nativeKeyEvent.repeatCount
                    val hasLongPressFlag = (event.nativeKeyEvent.flags and android.view.KeyEvent.FLAG_LONG_PRESS) != 0
                    if (TvOkKeyGuard.onOkKeyDown(repeat)) {
                        resetKeyPressState()
                        return@onPreviewKeyEvent true
                    }
                    // Immediately honor synthetic FLAG_LONG_PRESS dispatched by external TV Remote Simulator
                    if (repeat == 0 && hasLongPressFlag && latestOnLongClick != null) {
                        resetKeyPressState()
                        longPressConsumed = true
                        TvOkKeyGuard.markLongPressTriggered()
                        latestOnLongClick?.invoke()
                        return@onPreviewKeyEvent true
                    }
                    if (repeat == 0) {
                        resetKeyPressState()
                        armedByKeyDown = true
                        if (latestOnLongClick != null) {
                            longPressJob = scope.launch {
                                delay(TV_LONG_PRESS_MS)
                                if (armedByKeyDown) {
                                    armedByKeyDown = false
                                    longPressConsumed = true
                                    TvOkKeyGuard.markLongPressTriggered()
                                    latestOnLongClick?.invoke()
                                }
                            }
                        }
                    }
                    true
                }

                KeyEventType.KeyUp -> {
                    longPressJob?.cancel()
                    longPressJob = null
                    val shouldClick = armedByKeyDown && !longPressConsumed
                    val wasHandled = armedByKeyDown || longPressConsumed
                    armedByKeyDown = false
                    longPressConsumed = false
                    if (TvOkKeyGuard.onOkKeyUp()) {
                        return@onPreviewKeyEvent true
                    }
                    if (shouldClick && !TvOkKeyGuard.isClickSuppressed()) {
                        latestOnClick()
                    }
                    wasHandled
                }

                else -> false
            }
        }
        .focusable(enabled = enabled)
        .pointerInput(enabled, hasLongPress) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onTap = { latestOnClick() },
                onLongPress = if (hasLongPress) {
                    { latestOnLongClick?.invoke() }
                } else {
                    null
                }
            )
        }
}

/**
 * Primary 60fps Cinema Glass Android TV + Pointer Hover + Touch card/button focus modifier.
 * Uses pure GPU matrix transforms (scale + lift) with crisp specular focus rim and zero
 * per-frame shadow-blur re-rasterization so rapid D-Pad navigation stays butter-smooth on TV GPUs.
 */
fun Modifier.tvGlassFocusable(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp? = null,
    scaleOnFocus: Float? = null,
    borderlessWhenIdle: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val tokens = LocalNexusTokens.current
    val uiStyle = LocalAppUiStyle.current
    val resolvedCornerRadius = when (uiStyle) {
        AppUiStyleMode.PILL_GLASS -> (cornerRadius ?: tokens.radiusLg).coerceAtLeast(tokens.radiusLg)
        AppUiStyleMode.OPEN_CANVAS -> cornerRadius ?: tokens.radiusMd
        AppUiStyleMode.CINEMA_CLASSIC -> cornerRadius ?: tokens.radiusLg
    }
    var isFocused by remember { mutableStateOf(false) }
    // tvInteractive uses detectTapGestures without requesting focus on touch, so isFocused exclusively reflects D-Pad/keyboard/programmatic focus even on hybrid TV boxes.
    val isDpadFocused = isFocused
    val hoverInteractionSource = remember { MutableInteractionSource() }
    val isHovered by hoverInteractionSource.collectIsHoveredAsState()
    val isHighlighted = isDpadFocused || isHovered

    val shape = remember(resolvedCornerRadius) { RoundedCornerShape(resolvedCornerRadius) }
    val targetFocusedScale = (scaleOnFocus ?: tokens.focusScaleCard).coerceIn(1.0f, 1.06f)
    val idleScale = tokens.idleScaleCard
    val targetHoverProgress = if (targetFocusedScale > idleScale) {
        val minHoverScale = 1.018f.coerceAtMost(targetFocusedScale)
        ((1.0f + (targetFocusedScale - 1.0f) * 0.65f).coerceAtLeast(minHoverScale) - idleScale) /
            (targetFocusedScale - idleScale)
    } else {
        0.62f
    }

    // Single-coroutine GPU spring driving scale + lift + outer halo glow (cuts animation state allocations 3x)
    val focusProgress by animateFloatAsState(
        targetValue = when {
            isDpadFocused -> 1.0f
            isHovered -> targetHoverProgress
            else -> 0f
        },
        animationSpec = spring(dampingRatio = TV_SPRING_DAMPING, stiffness = TV_SPRING_STIFFNESS),
        label = "tvCardFocus"
    )
    val scale = idleScale + (targetFocusedScale - idleScale) * focusProgress
    val liftY = -2.0f * focusProgress
    val glowAlpha = focusProgress

    // Mode-aware surface geometry:
    // - OPEN_CANVAS: completely unboxed at rest — elements float cleanly on the open backdrop!
    // - PILL_GLASS: soft frosted floating capsules with generous curvature and luminous focus glow.
    // - CINEMA_CLASSIC: structured dark glass cards with subtle bevel hairlines.
    val showSurface = when (uiStyle) {
        AppUiStyleMode.OPEN_CANVAS -> isHighlighted || isSelected
        AppUiStyleMode.PILL_GLASS -> isHighlighted || isSelected || !borderlessWhenIdle
        AppUiStyleMode.CINEMA_CLASSIC -> isHighlighted || isSelected || !borderlessWhenIdle
    }
    val borderWidth = when {
        isDpadFocused -> tokens.focusBorderWidth
        isHovered -> tokens.focusBorderWidth * 0.85f
        uiStyle == AppUiStyleMode.CINEMA_CLASSIC && isSelected -> tokens.selectedBorderWidth
        uiStyle == AppUiStyleMode.CINEMA_CLASSIC && !borderlessWhenIdle -> tokens.idleBorderWidth
        else -> 0.dp
    }

    val openCanvasWashBrush = remember(palette, isHighlighted, isSelected) {
        when {
            isHighlighted -> Brush.horizontalGradient(
                listOf(
                    palette.accent.copy(alpha = (0.28f * palette.vibranceMultiplier).coerceIn(0.20f, 0.42f)),
                    palette.secondary.copy(alpha = (0.14f * palette.vibranceMultiplier).coerceIn(0.10f, 0.24f)),
                    palette.cardSurfaceBase.copy(alpha = 0.22f)
                )
            )
            isSelected -> Brush.horizontalGradient(
                listOf(
                    palette.accent.copy(alpha = 0.16f),
                    palette.accent.copy(alpha = 0.05f),
                    Color.Transparent
                )
            )
            else -> Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
        }
    }

    val pillIdleBrush = remember(palette, isHighlighted, isSelected) {
        when {
            isHighlighted || isSelected -> palette.glossyCardBrush(focused = isHighlighted, selected = isSelected)
            else -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (palette.oledBlackMode) 0.055f else 0.070f),
                    Color.White.copy(alpha = if (palette.oledBlackMode) 0.025f else 0.032f)
                )
            )
        }
    }

    val baseModifier = this
        .zIndex(if (isDpadFocused) 7f else if (isHovered) 5f else if (isSelected) 1f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = liftY
            clip = false
        }
        .drawBehind {
            if (glowAlpha > 0.01f) {
                // Vibrant dual-tone Android TV focus halo scaled dynamically by theme vibrance mode & UI style
                val v = palette.vibranceMultiplier * if (uiStyle == AppUiStyleMode.PILL_GLASS) 1.15f else 1.0f
                val baseCr = resolvedCornerRadius.toPx()
                val spreadOuter = (tokens.focusHaloWidth * 2.25f).toPx()
                drawRoundRect(
                    color = palette.focusHaloSecondary.copy(alpha = (0.13f * v * glowAlpha).coerceAtMost(0.32f)),
                    topLeft = Offset(-spreadOuter, -spreadOuter),
                    size = Size(size.width + spreadOuter * 2f, size.height + spreadOuter * 2f),
                    cornerRadius = CornerRadius(baseCr + spreadOuter, baseCr + spreadOuter)
                )
                val spreadMid = (tokens.focusHaloWidth * 1.30f).toPx()
                drawRoundRect(
                    color = palette.accent.copy(alpha = (0.22f * v * glowAlpha).coerceAtMost(0.46f)),
                    topLeft = Offset(-spreadMid, -spreadMid),
                    size = Size(size.width + spreadMid * 2f, size.height + spreadMid * 2f),
                    cornerRadius = CornerRadius(baseCr + spreadMid, baseCr + spreadMid)
                )
                val spreadInner = (tokens.focusHaloWidth * 0.58f).toPx()
                drawRoundRect(
                    color = palette.focusHaloPrimary.copy(alpha = (0.34f * v * glowAlpha).coerceAtMost(0.60f)),
                    topLeft = Offset(-spreadInner, -spreadInner),
                    size = Size(size.width + spreadInner * 2f, size.height + spreadInner * 2f),
                    cornerRadius = CornerRadius(baseCr + spreadInner, baseCr + spreadInner)
                )
            }
        }

    val surfaceModifier = if (showSurface) {
        val activeBrush = when (uiStyle) {
            AppUiStyleMode.OPEN_CANVAS -> openCanvasWashBrush
            AppUiStyleMode.PILL_GLASS -> pillIdleBrush
            AppUiStyleMode.CINEMA_CLASSIC -> palette.glossyCardBrush(focused = isHighlighted, selected = isSelected)
        }
        baseModifier
            .background(brush = activeBrush, shape = shape)
            // Draw crisp top specular highlight only on focused or Classic/Pill glass cards (keep Open Canvas calm)
            .then(
                if (uiStyle != AppUiStyleMode.OPEN_CANVAS || isHighlighted) {
                    Modifier.drawBehind {
                        val baseCr = resolvedCornerRadius.toPx()
                        val sheenAlpha = when {
                            isHighlighted -> (0.20f * palette.vibranceMultiplier).coerceAtMost(0.30f)
                            isSelected -> if (uiStyle == AppUiStyleMode.PILL_GLASS) 0.12f else 0.09f
                            else -> if (uiStyle == AppUiStyleMode.PILL_GLASS) 0.06f else 0.04f
                        }
                        val sheenH = (size.height * 0.30f).coerceAtMost(24.dp.toPx())
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = sheenAlpha),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = sheenH
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, sheenH),
                            cornerRadius = CornerRadius(baseCr, baseCr)
                        )
                    }
                } else {
                    Modifier
                }
            )
    } else {
        baseModifier
    }

    val bordered = if (borderWidth > 0.dp) {
        surfaceModifier.border(
            width = borderWidth,
            brush = palette.glossyBorderBrush(focused = isHighlighted, selected = isSelected),
            shape = shape
        )
    } else {
        surfaceModifier
    }

    bordered
        .hoverable(interactionSource = hoverInteractionSource)
        .tvInteractive(
            onFocusStateChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/**
 * Lightweight circular/pill playback control modifier for Video Player & Live TV OSD.
 * Uses pure GPU scale + lift + outer glow transforms for silky 60fps responsiveness during playback.
 */
fun Modifier.cinemaCircleFocusable(
    accentColor: Color,
    isActive: Boolean = false,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    val isDpadFocused = isFocused
    val hoverInteractionSource = remember { MutableInteractionSource() }
    val isHovered by hoverInteractionSource.collectIsHoveredAsState()
    val isHighlighted = isDpadFocused || isHovered

    // Single-coroutine GPU spring driving scale, lift, and glow alpha for OSD circle buttons
    val focusProgress by animateFloatAsState(
        targetValue = when {
            isDpadFocused -> 1.0f
            isHovered -> 0.6f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = TV_SPRING_DAMPING, stiffness = TV_SPRING_STIFFNESS),
        label = "cinemaControlFocus"
    )
    val restScale = if (isActive) 1.02f else tokens.idleScaleCircle
    val scale = restScale + (tokens.focusScaleCircle - restScale) * focusProgress
    val liftY = -3.0f * focusProgress
    val glowAlpha = focusProgress

    val bgColor = when {
        isDpadFocused -> accentColor.copy(alpha = 0.44f)
        isHovered -> accentColor.copy(alpha = 0.30f)
        isActive -> accentColor.copy(alpha = 0.16f)
        else -> Color(0x660A1114)
    }

    val borderColor = when {
        isDpadFocused -> Color.White.copy(alpha = 0.72f)
        isHovered -> Color.White.copy(alpha = 0.52f)
        else -> Color.Transparent
    }

    // Draw focus ring ONLY on active highlight so OSD playback controls stay silky & borderless at rest
    val borderWidth = if (isHighlighted) tokens.focusBorderWidth else 0.dp

    this
        .zIndex(if (isDpadFocused) 8f else if (isHovered) 6f else if (isActive) 2f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = liftY
            shape = CircleShape
            clip = false
        }
        .drawBehind {
            if (glowAlpha > 0.01f) {
                // Crisp multi-ring radial glow halo sized to stay cleanly within OSD bar gutters
                val outerRadius = (size.minDimension * 0.5f) + (tokens.focusHaloWidth * 2.35f).toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.36f * glowAlpha),
                            accentColor.copy(alpha = 0.46f * glowAlpha),
                            accentColor.copy(alpha = 0.18f * glowAlpha),
                            Color.Transparent
                        ),
                        radius = outerRadius
                    ),
                    radius = outerRadius
                )
            }
        }
        .background(bgColor, CircleShape)
        .then(
            if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, CircleShape) else Modifier
        )
        .hoverable(interactionSource = hoverInteractionSource)
        .tvInteractive(
            onFocusStateChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onLongClick = onLongClick,
            onClick = onClick
        )
}
