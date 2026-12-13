package tv.shree.nexus.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.model.TvUiMode

/**
 * Fresh, Zero-Hack Android TV D-Pad & Hybrid Touch Navigation Primitives for ShreeNexus.
 *
 * Core Design Rules:
 * 1. Exactly ONE focusable node per interactive button/card (never stack `.focusable()` + `.clickable()`).
 * 2. ZERO hidden overlapping focus trees & ZERO `FocusRequester.Cancel` traps.
 * 3. Active screens render cleanly through Compose's native 2D spatial focus engine.
 * 4. Background WebView stays warm via an unplaced [WarmBrowserHost] layout (`layout(0, 0) {}` when hidden),
 *    which preserves `remember`/WebView state while contributing ZERO bounds and ZERO focus nodes.
 */

/**
 * Coordinates hardware OK/Enter press release across transitions (e.g., long-pressing an item opens
 * a Dialog or overlay submenu whose first action immediately gains focus). Without this guard,
 * lingering KeyDown repeats and the eventual KeyUp from the held OK press immediately click item #0.
 */
internal object TvOkKeyGuard {
    @Volatile
    private var waitingForRelease: Boolean = false

    @Volatile
    private var suppressUntilUptimeMs: Long = 0L

    fun markLongPressTriggered(cooldownMs: Long = 360L) {
        waitingForRelease = true
        val deadline = SystemClock.uptimeMillis() + cooldownMs
        if (deadline > suppressUntilUptimeMs) {
            suppressUntilUptimeMs = deadline
        }
    }

    // Returns true when an incoming OK KeyDown must be suppressed (held repeat or inside cooldown)
    fun onOkKeyDown(repeatCount: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        if (waitingForRelease) {
            // If OS dropped the previous KeyUp across a window transition, allow a fresh press once cooldown elapses
            if (repeatCount == 0 && now >= suppressUntilUptimeMs) {
                waitingForRelease = false
                return false
            }
            return true
        }
        return now < suppressUntilUptimeMs
    }

    // Returns true when an incoming OK KeyUp belongs to the suppressed long-press release
    fun onOkKeyUp(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (waitingForRelease) {
            waitingForRelease = false
            val debounceDeadline = now + 90L
            if (debounceDeadline > suppressUntilUptimeMs) {
                suppressUntilUptimeMs = debounceDeadline
            }
            return true
        }
        return now < suppressUntilUptimeMs
    }

    fun isClickSuppressed(): Boolean =
        waitingForRelease || SystemClock.uptimeMillis() < suppressUntilUptimeMs
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvInteractive(
    enabled: Boolean = true,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLongClick by rememberUpdatedState(onLongClick)
    val scope = rememberCoroutineScope()
    var longPressJob by remember { mutableStateOf<Job?>(null) }
    var okPressedDown by remember { mutableStateOf(false) }
    var okLongTriggered by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            longPressJob?.cancel()
            longPressJob = null
        }
    }

    val tracked = this.onFocusChanged { state ->
        if (!state.isFocused) {
            longPressJob?.cancel()
            longPressJob = null
            okPressedDown = false
            okLongTriggered = false
        }
        onFocusChanged?.invoke(state.isFocused)
    }

    if (onLongClick != null) {
        tracked
            .onPreviewKeyEvent { event ->
                if (!enabled) return@onPreviewKeyEvent false
                val isOkKey = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                if (!isOkKey) return@onPreviewKeyEvent false

                when (event.type) {
                    KeyEventType.KeyDown -> {
                        val nativeRepeat = event.nativeKeyEvent.repeatCount
                        if (TvOkKeyGuard.onOkKeyDown(nativeRepeat)) {
                            longPressJob?.cancel()
                            longPressJob = null
                            okPressedDown = false
                            okLongTriggered = false
                            return@onPreviewKeyEvent true
                        }
                        if (!okPressedDown && nativeRepeat == 0) {
                            okPressedDown = true
                            okLongTriggered = false
                            longPressJob?.cancel()
                            longPressJob = scope.launch {
                                delay(480L)
                                if (okPressedDown && !okLongTriggered) {
                                    okLongTriggered = true
                                    TvOkKeyGuard.markLongPressTriggered()
                                    latestOnLongClick?.invoke()
                                }
                            }
                        } else if (okPressedDown && !okLongTriggered && nativeRepeat >= 2) {
                            // Some TV remotes emit fast key repeats without waiting a full 480ms
                            val downDuration = event.nativeKeyEvent.eventTime - event.nativeKeyEvent.downTime
                            if (downDuration >= 420L) {
                                longPressJob?.cancel()
                                longPressJob = null
                                okLongTriggered = true
                                TvOkKeyGuard.markLongPressTriggered()
                                latestOnLongClick?.invoke()
                            }
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        longPressJob?.cancel()
                        longPressJob = null
                        val wasPressedHere = okPressedDown
                        val wasLong = okLongTriggered
                        okPressedDown = false
                        okLongTriggered = false
                        if (TvOkKeyGuard.onOkKeyUp()) {
                            return@onPreviewKeyEvent true
                        }
                        if (wasPressedHere && !wasLong && !TvOkKeyGuard.isClickSuppressed()) {
                            latestOnClick()
                        }
                        true
                    }
                    else -> false
                }
            }
            .combinedClickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = { if (!TvOkKeyGuard.isClickSuppressed()) latestOnClick() },
                onLongClick = {
                    TvOkKeyGuard.markLongPressTriggered()
                    latestOnLongClick?.invoke()
                }
            )
    } else {
        tracked
            .onPreviewKeyEvent { event ->
                if (!enabled) return@onPreviewKeyEvent false
                val isOkKey = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                if (!isOkKey) return@onPreviewKeyEvent false

                when (event.type) {
                    KeyEventType.KeyDown -> {
                        val nativeRepeat = event.nativeKeyEvent.repeatCount
                        if (TvOkKeyGuard.onOkKeyDown(nativeRepeat)) {
                            okPressedDown = false
                            return@onPreviewKeyEvent true
                        }
                        if (nativeRepeat == 0) {
                            okPressedDown = true
                        }
                        // Consume all hardware OK KeyDown repeats so .clickable never fires mid-hold
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val suppressed = TvOkKeyGuard.onOkKeyUp()
                        val shouldClick = !suppressed && okPressedDown && !TvOkKeyGuard.isClickSuppressed()
                        okPressedDown = false
                        if (shouldClick) {
                            latestOnClick()
                        }
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = { if (!TvOkKeyGuard.isClickSuppressed()) latestOnClick() }
            )
    }
}

/**
 * Excludes decorative child widgets (such as a `Switch` inside a clickable settings row)
 * from creating a redundant D-Pad focus stop while keeping touch clicks working.
 */
fun Modifier.tvSkipFocus(): Modifier = this.focusProperties {
    canFocus = false
}

/**
 * Native Compose 1.7 TV focus memory for standard layout containers (`Row`, `Column`, `Box`).
 * Automatically remembers the last focused child when focus leaves (e.g. to the Sidebar)
 * and restores focus back to that exact child when re-entering.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvFocusMemory(): Modifier = this
    .focusGroup()
    .focusRestorer()

/**
 * Native Compose 1.7 TV focus memory for lazy containers (`LazyRow`, `LazyColumn`, `LazyVerticalGrid`).
 * Lazy containers already form a focus group, so `focusRestorer()` alone restores the exact
 * last-focused card/row/channel when navigating away and returning (Netflix / YouTube TV feel).
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvLazyFocusMemory(): Modifier = this
    .focusRestorer()

/**
 * Touch-only modal backdrop scrim: dismisses on touchscreen tap outside the modal,
 * while remaining completely invisible to Android TV D-Pad focus traversal.
 */
fun Modifier.tvScrimDismiss(onDismiss: () -> Unit): Modifier = this
    .focusProperties { canFocus = false }
    .pointerInput(onDismiss) {
        detectTapGestures { onDismiss() }
    }

/**
 * Clean modal card surface modifier: swallows background taps inside the card and supports
 * hardware Escape key dismissal WITHOUT stealing or blocking child D-Pad focus.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvModalSurface(
    onDismiss: (() -> Unit)? = null,
    lockFocusExit: Boolean = false
): Modifier = this
    .pointerInput(Unit) {
        detectTapGestures { /* absorb tap inside modal card */ }
    }
    .then(
        if (lockFocusExit) {
            Modifier
                .focusGroup()
                .focusProperties {
                    exit = { FocusRequester.Cancel }
                }
        } else {
            Modifier
        }
    )
    .then(
        if (onDismiss != null) {
            Modifier.onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.Escape || event.key == Key.Back)) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
        } else {
            Modifier
        }
    )

/**
 * Places initial focus onto a real interactive child button when a modal dialog or fullscreen
 * overlay appears. Never attach to non-focusable container layouts.
 */
@Composable
fun TvModalFocusAnchor(
    focusRequester: FocusRequester,
    enabled: Boolean = true,
    vararg keys: Any?,
    extraSettleDelayMs: Long = 0L,
    skipRetryIfFocused: (() -> Boolean)? = null
) {
    LaunchedEffect(enabled, *keys) {
        if (!enabled) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (skipRetryIfFocused?.invoke() != true) {
            runCatching { focusRequester.requestFocus() }
        }
        delay(60L)
        if (skipRetryIfFocused?.invoke() != true) {
            runCatching { focusRequester.requestFocus() }
        }
        if (extraSettleDelayMs > 0L) {
            delay(extraSettleDelayMs)
            if (skipRetryIfFocused?.invoke() != true) {
                runCatching { focusRequester.requestFocus() }
            }
        }
    }
}

/**
 * Keeps the WebView-backed Browser screen alive in composition across tab switches WITHOUT
 * placing it in the layout or focus tree when hidden.
 *
 * Unlike `graphicsLayer { translationX = ... }` + `FocusRequester.Cancel` (which leaves an invisible
 * overlapping focus wall that breaks D-Pad Right from the Sidebar!), an unplaced `Layout` produces
 * zero layout bounds, zero hit-test area, and zero focus nodes when `isVisible == false`.
 */
@Composable
fun WarmBrowserHost(
    isVisible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        if (!isVisible) {
            // Keep child alive in Composition (WebViews & tabs stay in RAM), but DO NOT place it!
            layout(0, 0) {}
        } else {
            val placeables = measurables.map { it.measure(constraints) }
            val width = placeables.maxOfOrNull { it.width } ?: constraints.maxWidth
            val height = placeables.maxOfOrNull { it.height } ?: constraints.maxHeight
            layout(width, height) {
                placeables.forEach { it.placeRelative(0, 0) }
            }
        }
    }
}

fun KeyEvent.isTvConfirmKey(): Boolean =
    type == KeyEventType.KeyDown &&
        (key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter)

fun KeyEvent.isTvDirectionKey(): Boolean =
    key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight

fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    val noTouchscreen = !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    return isTvMode || hasLeanback || noTouchscreen
}

fun resolveLeanbackMode(context: Context, mode: TvUiMode): Boolean = when (mode) {
    TvUiMode.LEANBACK -> true
    TvUiMode.STANDARD -> false
    TvUiMode.AUTO -> isAndroidTvDevice(context)
}

@Composable
fun LeanbackRemoteHintsBar(
    palette: NexusPalette,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    val tokens = LocalNexusTokens.current
    Row(
        modifier = modifier
            .tvSkipFocus()
            .clip(RoundedCornerShape(tokens.radiusSm))
            .background(Color(0xB8050D0A))
            .border(tokens.idleBorderWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusSm))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        hints.forEach { (keyBadge, actionLabel) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = keyBadge,
                    color = Color.Black,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.accent.copy(alpha = 0.92f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                Text(
                    text = actionLabel,
                    color = palette.textSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
