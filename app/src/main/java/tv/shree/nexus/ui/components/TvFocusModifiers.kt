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
import androidx.compose.ui.draw.drawWithCache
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
// Smoothly damped GPU focus spring (~140ms settle) for silky D-pad card & pill glide
private const val TV_SPRING_DAMPING = 0.90f
private const val TV_SPRING_STIFFNESS = 460f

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
    rippleState: CrystalTouchRippleState? = null,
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
        rippleState?.onPressRelease()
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
                        rippleState?.onPressDown(null)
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
                    rippleState?.onPressRelease()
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
                onPress = { offset ->
                    rippleState?.onPressDown(offset)
                    tryAwaitRelease()
                    rippleState?.onPressRelease()
                },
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
    val crystalQuality = LocalCrystalQualityMode.current
    val resolvedCornerRadius = cornerRadius ?: tokens.radiusLg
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

    // Keep State handle directly so focus frames never recompose the card tree
    val focusProgressState = animateFloatAsState(
        targetValue = when {
            isDpadFocused -> 1.0f
            isHovered -> targetHoverProgress
            else -> 0f
        },
        animationSpec = spring(dampingRatio = TV_SPRING_DAMPING, stiffness = TV_SPRING_STIFFNESS),
        label = "tvCardFocus"
    )
    val rippleState = rememberCrystalTouchRippleState()

    val showSurface = isHighlighted || isSelected || !borderlessWhenIdle
    // Liquid crystal glass Fresnel rim: crisp edge highlight even at rest on cards/pills, pure white-accent pop on highlight
    val borderWidth = when {
        isDpadFocused -> tokens.focusBorderWidth * 1.15f
        isHovered -> tokens.focusBorderWidth * 0.95f
        isSelected -> (tokens.selectedBorderWidth * 1.25f).coerceAtLeast(1.0.dp)
        !borderlessWhenIdle -> (tokens.idleBorderWidth * 1.15f).coerceAtLeast(0.9.dp)
        else -> 0.dp
    }

    // Apply GPU transform & multi-ring outer halo inside Layer/Draw phases only (zero recomposition per frame)
    val baseModifier = this
        .zIndex(if (isDpadFocused) 7f else if (isHovered) 5f else if (isSelected) 1f else 0f)
        .graphicsLayer {
            val fp = focusProgressState.value
            val press = rippleState.pressProgress.value
            val scale = (idleScale + (targetFocusedScale - idleScale) * fp - (press * 0.016f)).coerceAtLeast(0.95f)
            scaleX = scale
            scaleY = scale
            translationY = -2.0f * fp + (press * 1.1f)
            clip = false
        }
        .drawWithCache {
            val v = palette.vibranceMultiplier
            val baseCr = resolvedCornerRadius.toPx()
            val spreadOuter = (tokens.focusHaloWidth * 2.25f).toPx()
            val spreadMid = (tokens.focusHaloWidth * 1.30f).toPx()
            val spreadInner = (tokens.focusHaloWidth * 0.58f).toPx()
            val outerCr = CornerRadius(baseCr + spreadOuter, baseCr + spreadOuter)
            val midCr = CornerRadius(baseCr + spreadMid, baseCr + spreadMid)
            val innerCr = CornerRadius(baseCr + spreadInner, baseCr + spreadInner)
            val outerSize = Size(size.width + spreadOuter * 2f, size.height + spreadOuter * 2f)
            val midSize = Size(size.width + spreadMid * 2f, size.height + spreadMid * 2f)
            val innerSize = Size(size.width + spreadInner * 2f, size.height + spreadInner * 2f)
            onDrawBehind {
                val glowAlpha = focusProgressState.value
                if (glowAlpha > 0.01f) {
                    // Draw dual-tone TV focus halo scaled dynamically by theme vibrance mode
                    drawRoundRect(
                        color = palette.focusHaloSecondary.copy(alpha = (0.14f * v * glowAlpha).coerceAtMost(0.32f)),
                        topLeft = Offset(-spreadOuter, -spreadOuter),
                        size = outerSize,
                        cornerRadius = outerCr
                    )
                    drawRoundRect(
                        color = palette.accent.copy(alpha = (0.24f * v * glowAlpha).coerceAtMost(0.46f)),
                        topLeft = Offset(-spreadMid, -spreadMid),
                        size = midSize,
                        cornerRadius = midCr
                    )
                    drawRoundRect(
                        color = palette.focusHaloPrimary.copy(alpha = (0.34f * v * glowAlpha).coerceAtMost(0.60f)),
                        topLeft = Offset(-spreadInner, -spreadInner),
                        size = innerSize,
                        cornerRadius = innerCr
                    )
                }
            }
        }

    val surfaceModifier = if (showSurface) {
        baseModifier
            .background(
                brush = palette.glossyCardBrush(focused = isHighlighted, selected = isSelected),
                shape = shape
            )
            .drawWithCache {
                val crPx = resolvedCornerRadius.toPx()
                onDrawBehind {
                    drawMultiLayerCrystalRefraction(
                        palette = palette,
                        cornerRadiusPx = crPx,
                        focusProgress = focusProgressState.value,
                        isHighlighted = isHighlighted,
                        isSelected = isSelected,
                        pressProgress = rippleState.pressProgress.value,
                        rippleOrigin = rippleState.pressOrigin,
                        rippleProgress = rippleState.rippleProgress.value,
                        rippleAlpha = rippleState.rippleAlpha.value,
                        isCircle = false,
                        qualityMode = crystalQuality
                    )
                }
            }
    } else {
        baseModifier.drawWithCache {
            val crPx = resolvedCornerRadius.toPx()
            onDrawBehind {
                if (rippleState.rippleAlpha.value > 0.01f) {
                    drawMultiLayerCrystalRefraction(
                        palette = palette,
                        cornerRadiusPx = crPx,
                        focusProgress = focusProgressState.value,
                        isHighlighted = false,
                        isSelected = false,
                        pressProgress = rippleState.pressProgress.value,
                        rippleOrigin = rippleState.pressOrigin,
                        rippleProgress = rippleState.rippleProgress.value,
                        rippleAlpha = rippleState.rippleAlpha.value,
                        isCircle = false,
                        qualityMode = crystalQuality
                    )
                }
            }
        }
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
            rippleState = rippleState,
            onFocusStateChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/**
 * Liquid-Crystal circular/pill playback control modifier for Video Player & Live TV OSD.
 * Renders a glossy glass lens orb with upper catchlight glaze, Fresnel diagonal rim, and
 * silky 60fps GPU scale + lift + radial glow transforms.
 */
fun Modifier.cinemaCircleFocusable(
    accentColor: Color,
    isActive: Boolean = false,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val tokens = LocalNexusTokens.current
    val crystalQuality = LocalCrystalQualityMode.current
    var isFocused by remember { mutableStateOf(false) }
    val isDpadFocused = isFocused
    val hoverInteractionSource = remember { MutableInteractionSource() }
    val isHovered by hoverInteractionSource.collectIsHoveredAsState()
    val isHighlighted = isDpadFocused || isHovered

    // Keep State handle so OSD button focus animations never trigger recompositions
    val focusProgressState = animateFloatAsState(
        targetValue = when {
            isDpadFocused -> 1.0f
            isHovered -> 0.6f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = TV_SPRING_DAMPING, stiffness = TV_SPRING_STIFFNESS),
        label = "cinemaControlFocus"
    )
    val rippleState = rememberCrystalTouchRippleState()
    val restScale = if (isActive) 1.02f else tokens.idleScaleCircle

    val orbBrush = remember(accentColor, isDpadFocused, isHovered, isActive) {
        when {
            isDpadFocused -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.28f),
                    accentColor.copy(alpha = 0.56f),
                    Color(0xCC061014)
                )
            )
            isHovered -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.20f),
                    accentColor.copy(alpha = 0.38f),
                    Color(0xBE061014)
                )
            )
            isActive -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.16f),
                    accentColor.copy(alpha = 0.26f),
                    Color(0xB8071116)
                )
            )
            else -> Brush.linearGradient(
                colors = listOf(
                    Color(0x7A243842),
                    Color(0x8E0D181E),
                    Color(0xA6060D11)
                )
            )
        }
    }

    val rimBrush = remember(accentColor, isDpadFocused, isHovered, isActive) {
        when {
            isDpadFocused -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.96f),
                    accentColor.copy(alpha = 0.78f),
                    Color.White.copy(alpha = 0.88f)
                )
            )
            isHovered -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.78f),
                    accentColor.copy(alpha = 0.56f),
                    Color.White.copy(alpha = 0.68f)
                )
            )
            isActive -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.68f),
                    accentColor.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.56f)
                )
            )
            else -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.54f),
                    Color.White.copy(alpha = 0.14f),
                    accentColor.copy(alpha = 0.22f),
                    Color.White.copy(alpha = 0.44f)
                )
            )
        }
    }

    val borderWidth = when {
        isDpadFocused -> tokens.focusBorderWidth * 1.15f
        isHovered -> tokens.focusBorderWidth
        else -> 1.0.dp
    }

    // Transform orb scale/lift and draw cached radial halo strictly in Layer/Draw phases
    this
        .zIndex(if (isDpadFocused) 8f else if (isHovered) 6f else if (isActive) 2f else 0f)
        .graphicsLayer {
            val fp = focusProgressState.value
            val press = rippleState.pressProgress.value
            val scale = (restScale + (tokens.focusScaleCircle - restScale) * fp - (press * 0.022f)).coerceAtLeast(0.93f)
            scaleX = scale
            scaleY = scale
            translationY = -3.0f * fp + (press * 1.4f)
            shape = CircleShape
            clip = false
        }
        .drawWithCache {
            val outerRadius = (size.minDimension * 0.5f) + (tokens.focusHaloWidth * 2.35f).toPx()
            val cachedHaloBrush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.36f),
                    accentColor.copy(alpha = 0.46f),
                    accentColor.copy(alpha = 0.18f),
                    Color.Transparent
                ),
                radius = outerRadius.coerceAtLeast(1f)
            )
            onDrawBehind {
                val glowAlpha = focusProgressState.value
                if (glowAlpha > 0.01f) {
                    drawCircle(
                        brush = cachedHaloBrush,
                        radius = outerRadius,
                        alpha = glowAlpha.coerceIn(0f, 1f)
                    )
                }
            }
        }
        .background(orbBrush, CircleShape)
        .drawWithCache {
            onDrawBehind {
                drawCircleCrystalRefraction(
                    accentColor = accentColor,
                    focusProgress = focusProgressState.value,
                    isHighlighted = isHighlighted,
                    isActive = isActive,
                    pressProgress = rippleState.pressProgress.value,
                    rippleOrigin = rippleState.pressOrigin,
                    rippleProgress = rippleState.rippleProgress.value,
                    rippleAlpha = rippleState.rippleAlpha.value,
                    qualityMode = crystalQuality
                )
            }
        }
        .border(borderWidth, rimBrush, CircleShape)
        .hoverable(interactionSource = hoverInteractionSource)
        .tvInteractive(
            rippleState = rippleState,
            onFocusStateChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onLongClick = onLongClick,
            onClick = onClick
        )
}
