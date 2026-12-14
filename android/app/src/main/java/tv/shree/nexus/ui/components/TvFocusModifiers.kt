package tv.shree.nexus.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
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
// SHREENEXUS TV INTERACTION & FOCUS VISUAL ENGINE
// ============================================================================
// Design rules:
// 1. Strict SINGLE focus node per interactive control (never combine clickable + focusable).
// 2. Phantom-click-proof OK/Enter state machine: KeyDown arms press, long-press fires at
//    480ms and disarms short click, KeyUp triggers onClick ONLY if armed on this same node,
//    and losing focus immediately cancels any armed press or long-press timer.
// 3. Global TvOkKeyGuard prevents Hold-OK -> context menu open from leaking the trailing
//    KeyUp event into the newly focused menu item or ShreeSurf pointer overlay.
// 4. Pixel-sharp 1.0f idle scale, true transparent idle support for borderlessWhenIdle,
//    and a single clean specular focus ring without double-border artifacts.
// ============================================================================

private const val TV_LONG_PRESS_MS = 480L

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

    fun markLongPressTriggered() {
        awaitingReleaseAfterLongPress = true
        suppressClickUntilMs = SystemClock.uptimeMillis() + 550L
    }

    /**
     * Returns true if this OK KeyDown repeat belongs to an already-consumed long press
     * and must be swallowed.
     */
    fun onOkKeyDown(repeat: Int): Boolean {
        if (awaitingReleaseAfterLongPress) {
            if (repeat > 0) {
                suppressClickUntilMs = SystemClock.uptimeMillis() + 300L
                return true
            }
            // Fresh press (repeat == 0) means the previous key was already released
            awaitingReleaseAfterLongPress = false
            suppressClickUntilMs = 0L
        } else if (repeat == 0) {
            suppressClickUntilMs = 0L
        }
        return false
    }

    /**
     * Returns true if this OK KeyUp belongs to a recently fired long press and must be
     * swallowed without dispatching a click.
     */
    fun onOkKeyUp(): Boolean {
        if (awaitingReleaseAfterLongPress) {
            awaitingReleaseAfterLongPress = false
            suppressClickUntilMs = SystemClock.uptimeMillis() + 200L
            return true
        }
        return false
    }

    fun isClickSuppressed(): Boolean {
        return awaitingReleaseAfterLongPress || SystemClock.uptimeMillis() < suppressClickUntilMs
    }
}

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
                    if (TvOkKeyGuard.onOkKeyDown(repeat)) {
                        resetKeyPressState()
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
 * Primary Glassmorphic Android TV + Pointer Hover + Touch card/button focus modifier.
 * - Responds seamlessly to BOTH Android TV D-Pad focus and mouse/air-mouse/trackpad pointer hover.
 * - Truly transparent when `borderlessWhenIdle == true` and neither focused, hovered, nor selected.
 * - Smooth spring GPU scale, subtle upward lift, animated border width, and glowing elevation shadow.
 */
fun Modifier.tvGlassFocusable(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp = 14.dp,
    scaleOnFocus: Float = 1.0f,
    borderlessWhenIdle: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    val hoverInteractionSource = remember { MutableInteractionSource() }
    val isHovered by hoverInteractionSource.collectIsHoveredAsState()
    val isHighlighted = isFocused || isHovered

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val targetFocusedScale = if (scaleOnFocus > 1.0f) {
        scaleOnFocus.coerceIn(1.0f, 1.07f)
    } else {
        tokens.focusScaleCard
    }
    // Hover uses a slightly gentler pop than full TV D-Pad focus so mouse & remote feel distinct yet cohesive
    val targetHoverScale = (1.0f + (targetFocusedScale - 1.0f) * 0.68f).coerceAtLeast(1.018f)

    // Smooth spring scale animation on D-Pad focus or pointer hover
    val scale by animateFloatAsState(
        targetValue = when {
            isFocused -> targetFocusedScale
            isHovered -> targetHoverScale
            else -> tokens.idleScaleCard
        },
        animationSpec = spring(dampingRatio = 0.66f, stiffness = Spring.StiffnessMedium),
        label = "tvCardScale"
    )
    // Subtle vertical float-lift so active/hovered cards visually separate from the background grid
    val liftY by animateFloatAsState(
        targetValue = when {
            isFocused -> -3.8f
            isHovered -> -2.4f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium),
        label = "tvCardLift"
    )
    // Dynamic ambient + spot accent glow elevation on focus, hover, or active selection
    val glowElevation by animateDpAsState(
        targetValue = when {
            isFocused -> 16.dp
            isHovered -> 10.dp
            isSelected -> 4.dp
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium),
        label = "tvCardElevation"
    )
    // Smooth border stroke animation between idle, selected, hover, and focus states
    val animatedBorderWidth by animateDpAsState(
        targetValue = when {
            isFocused -> tokens.focusBorderWidth
            isHovered -> (tokens.focusBorderWidth * 0.86f).coerceAtLeast(1.35.dp)
            isSelected -> tokens.selectedBorderWidth
            !borderlessWhenIdle -> tokens.idleBorderWidth
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "tvCardBorderWidth"
    )

    val showSurface = isHighlighted || isSelected || !borderlessWhenIdle

    val baseModifier = this
        .zIndex(if (isFocused) 7f else if (isHovered) 5f else if (isSelected) 1f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = liftY
        }
        .then(
            if (glowElevation > 0.dp) {
                Modifier.shadow(
                    elevation = glowElevation,
                    shape = shape,
                    ambientColor = palette.accent,
                    spotColor = palette.accent
                )
            } else {
                Modifier
            }
        )
        .clip(shape)

    val surfaceModifier = if (showSurface) {
        baseModifier.background(
            brush = palette.glossyCardBrush(focused = isHighlighted, selected = isSelected),
            shape = shape
        )
    } else {
        baseModifier
    }

    val bordered = if (animatedBorderWidth > 0.dp) {
        surfaceModifier.border(
            width = animatedBorderWidth,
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
 * Supports smooth spring scale, lift, and glow on both TV D-Pad focus and mouse/air-mouse hover.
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
    val hoverInteractionSource = remember { MutableInteractionSource() }
    val isHovered by hoverInteractionSource.collectIsHoveredAsState()
    val isHighlighted = isFocused || isHovered

    val scale by animateFloatAsState(
        targetValue = when {
            isFocused -> tokens.focusScaleCircle
            isHovered -> (1.0f + (tokens.focusScaleCircle - 1.0f) * 0.7f).coerceAtLeast(1.04f)
            isActive -> 1.02f
            else -> tokens.idleScaleCircle
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "cinemaControlScale"
    )
    val liftY by animateFloatAsState(
        targetValue = when {
            isFocused -> -3.5f
            isHovered -> -2.2f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium),
        label = "cinemaControlLift"
    )
    val glowElevation by animateDpAsState(
        targetValue = when {
            isFocused -> 12.dp
            isHovered -> 8.dp
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "cinemaControlElevation"
    )

    val bgColor = when {
        isFocused -> accentColor.copy(alpha = 0.36f)
        isHovered -> accentColor.copy(alpha = 0.28f)
        isActive -> accentColor.copy(alpha = 0.22f)
        else -> Color(0x660A1414)
    }

    val borderColor = when {
        isFocused -> Color.White
        isHovered -> Color.White.copy(alpha = 0.88f)
        isActive -> accentColor.copy(alpha = 0.85f)
        else -> Color(0x42FFFFFF)
    }

    val borderWidth = if (isHighlighted) tokens.focusBorderWidth else if (isActive) 1.25.dp else 0.9.dp

    this
        .zIndex(if (isFocused) 8f else if (isHovered) 6f else if (isActive) 2f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = liftY
        }
        .then(
            if (glowElevation > 0.dp) {
                Modifier.shadow(
                    elevation = glowElevation,
                    shape = CircleShape,
                    ambientColor = accentColor,
                    spotColor = accentColor
                )
            } else {
                Modifier
            }
        )
        .clip(CircleShape)
        .background(bgColor, CircleShape)
        .border(borderWidth, borderColor, CircleShape)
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
