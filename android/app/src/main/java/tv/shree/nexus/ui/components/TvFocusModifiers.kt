package tv.shree.nexus.ui.components

import android.app.Activity
import android.media.audiofx.LoudnessEnhancer
import android.view.WindowManager
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
// SHREENEXUS TV INTERACTION & FOCUS VISUAL ENGINE (CLEAN REBUILD)
// ============================================================================
// Design rules:
// 1. Strict SINGLE focus node per interactive control (never combine clickable + focusable).
// 2. Phantom-click-proof OK/Enter state machine: KeyDown arms press, long-press fires at
//    480ms and disarms short click, KeyUp triggers onClick ONLY if armed on this same node,
//    and losing focus immediately cancels any armed press or long-press timer.
// 3. Zero-clip GPU scaling with snappy 110ms timing and crisp high-contrast TV focus ring.
// ============================================================================

private const val TV_LONG_PRESS_MS = 480L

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
                    val isInitial = event.nativeKeyEvent.repeatCount == 0
                    if (isInitial) {
                        resetKeyPressState()
                        armedByKeyDown = true
                        if (latestOnLongClick != null) {
                            longPressJob = scope.launch {
                                delay(TV_LONG_PRESS_MS)
                                if (armedByKeyDown) {
                                    armedByKeyDown = false
                                    longPressConsumed = true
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
                    if (shouldClick) {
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
 * Primary Glassmorphic Android TV + Touch card/button focus modifier.
 * Renders a crisp high-visibility focus border + subtle GPU pop without clipping edges.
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

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val targetFocusedScale = if (scaleOnFocus > 1.0f) scaleOnFocus.coerceAtMost(1.04f) else tokens.focusScaleCard
    val scale by animateFloatAsState(
        targetValue = if (isFocused) targetFocusedScale else tokens.idleScaleCard,
        animationSpec = tween(durationMillis = 110),
        label = "tvCardScale"
    )

    val cardModifier = this
        .zIndex(if (isFocused) 4f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(shape)
        .background(
            brush = palette.glossyCardBrush(isFocused = isFocused, isSelected = isSelected),
            shape = shape
        )

    val bordered = when {
        isFocused -> cardModifier
            .border(tokens.focusBorderWidth, palette.accent, shape)
            .border(0.9.dp, Color.White.copy(alpha = 0.85f), shape)
        isSelected -> cardModifier
            .border(tokens.selectedBorderWidth, palette.glossyBorderBrush(false, true), shape)
        !borderlessWhenIdle -> cardModifier
            .border(tokens.idleBorderWidth, palette.glossyBorderBrush(false, false), shape)
        else -> cardModifier
    }

    bordered.tvInteractive(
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
 * Zero heavy animations or gradient churn while video is decoding underneath.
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

    val scale by animateFloatAsState(
        targetValue = if (isFocused) tokens.focusScaleCircle else tokens.idleScaleCircle,
        animationSpec = tween(durationMillis = 95),
        label = "cinemaControlScale"
    )

    val bgColor = when {
        isFocused -> accentColor.copy(alpha = 0.34f)
        isActive -> accentColor.copy(alpha = 0.20f)
        else -> Color(0x700A1414)
    }

    val borderColor = when {
        isFocused -> Color.White
        isActive -> accentColor.copy(alpha = 0.78f)
        else -> Color(0x42FFFFFF)
    }

    val borderWidth = if (isFocused) tokens.focusBorderWidth else 0.9.dp

    this
        .zIndex(if (isFocused) 6f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(CircleShape)
        .background(bgColor, CircleShape)
        .border(borderWidth, borderColor, CircleShape)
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
 * Keeps the Android TV / phone screen awake while video or Live TV is actively playing.
 */
@Composable
fun KeepScreenOnEffect(keepOn: Boolean) {
    val context = LocalContext.current
    val activity = remember(context) {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is Activity) break
            ctx = ctx.baseContext
        }
        ctx as? Activity
    }
    DisposableEffect(activity, keepOn) {
        if (keepOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/**
 * Hardware-assisted Voice / Dialogue Clarity Boost via Android AudioEffect LoudnessEnhancer.
 */
@Composable
fun DialogueBoostEffect(audioSessionId: Int, enabled: Boolean) {
    DisposableEffect(audioSessionId, enabled) {
        var enhancer: LoudnessEnhancer? = null
        if (enabled && audioSessionId > 0) {
            runCatching {
                enhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(650) // +6.5 dB clean speech/dialogue boost without harsh clipping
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
