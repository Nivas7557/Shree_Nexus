package tv.shree.nexus.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import tv.shree.nexus.model.TvUiMode
import java.util.concurrent.atomic.AtomicLong

private val tvFocusTrapIdGen = AtomicLong(1L)

// ============================================================================
// SHREENEXUS TV FOCUS, D-PAD NAVIGATION & FOCUS-TRAP ENGINE
// ============================================================================
// Architecture guarantees:
// 1. Every modal, drawer, dialog, and fullscreen OSD traps D-Pad focus by default
//    (exit = FocusRequester.Cancel) so focus can NEVER escape to background UI.
// 2. Back / Escape uses bottom-up onKeyEvent so child text inputs handle Back first
//    to close the keyboard before a subsequent Back dismisses the modal.
// 3. Backdrop scrims are strictly non-focusable (canFocus = false) and never steal D-Pad.
// 4. TvModalFocusAnchor acquires focus deterministically on first frame attachment and
//    immediately stops retrying once acquired — never yanking focus away from the user.
// 5. Hidden kept-alive hosts (WarmBrowserHost) hard-block both focus entry and key leaks.
// ============================================================================

/**
 * Resolves whether Android TV 10-foot Leanback UX should be active.
 * AUTO detects hardware Android TV / Google TV / Leanback devices automatically.
 */
fun resolveLeanbackMode(context: Context, mode: TvUiMode): Boolean {
    return when (mode) {
        TvUiMode.LEANBACK -> true
        TvUiMode.STANDARD -> false
        TvUiMode.AUTO -> {
            val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            val isTvUi = uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
            val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            isTvUi || hasLeanback
        }
    }
}

/**
 * Safe focus grouping marker kept binary/source-compatible without wrapping dynamic
 * lazy/animated containers in Compose focusGroup(), which can trigger
 * IllegalStateException: ActiveParent must have a focusedChild on Android TV.
 * TvDpadEngine tracks per-layer last-focused nodes safely outside Compose's FocusTarget tree.
 */
fun Modifier.tvFocusMemory(): Modifier = this

/**
 * Excludes decorative, non-interactive, or touch-only elements from TV D-Pad traversal.
 */
fun Modifier.tvSkipFocus(): Modifier = this.focusProperties { canFocus = false }

/**
 * Ironclad TV D-Pad Focus Trap for dialogs, drawers, side panels, and fullscreen overlays.
 *
 * - Activates a dedicated [tvDpadModalLayer] while [enabled] is true so D-Pad navigation
 *   stays strictly inside the modal without wrapping dynamic children in `focusGroup()`.
 * - Handles Back / Escape via bottom-up `onKeyEvent` so child `TvGlassTextField` editors
 *   always intercept Back first to close the keyboard instead of dismissing the dialog.
 * - Absorbs pointer taps inside the surface without creating a focusable background node.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvFocusTrap(
    enabled: Boolean = true,
    onDismiss: (() -> Unit)? = null,
    modalLayer: TvDpadLayer? = null
): Modifier = composed {
    val latestDismiss by rememberUpdatedState(onDismiss)
    val director = LocalTvDpadDirector.current
    val ownTrapId = remember { "trap_${tvFocusTrapIdGen.getAndIncrement()}" }
    val ownTrapLayer = if (modalLayer == null) rememberTvDpadLayer(ownTrapId) else null
    val activeModalLayer = modalLayer ?: ownTrapLayer
    var backArmed by remember { mutableStateOf(false) }

    this
        .tvDpadModalLayer(enabled = enabled, externalLayer = activeModalLayer)
        .onFocusChanged { state ->
            if (!state.hasFocus) {
                backArmed = false
            }
        }
        .onKeyEvent { event ->
            val isTopActive = activeModalLayer == null || director == null || director.isTopOrDescendantOfTopModal(activeModalLayer)
            if (!enabled || !isTopActive) {
                return@onKeyEvent false
            }
            if (event.key == Key.Tab) {
                return@onKeyEvent true
            }
            val dismiss = latestDismiss ?: return@onKeyEvent false
            if (event.key != Key.Back && event.key != Key.Escape) {
                return@onKeyEvent false
            }
            when (event.type) {
                KeyEventType.KeyDown -> {
                    if (event.nativeKeyEvent.repeatCount == 0) {
                        backArmed = true
                    }
                    true
                }
                KeyEventType.KeyUp -> {
                    if (backArmed) {
                        backArmed = false
                        dismiss()
                    }
                    true
                }
                else -> false
            }
        }
        .pointerInput(Unit) {
            // Consume taps on the panel background without adding a focusable node
            detectTapGestures { }
        }
}

/**
 * Modal / sheet / drawer surface wrapper.
 *
 * Defaults [lockFocusExit] to `true` so ALL dialogs, side drawers, context menus,
 * and player sheets across the app trap D-Pad focus cleanly by default and never leak
 * focus into underlying screens or the navigation sidebar.
 */
fun Modifier.tvModalSurface(
    onDismiss: (() -> Unit)? = null,
    lockFocusExit: Boolean = true,
    modalLayer: TvDpadLayer? = null
): Modifier = this.tvFocusTrap(
    enabled = lockFocusExit,
    onDismiss = onDismiss,
    modalLayer = modalLayer
)

/**
 * Non-focusable dark scrim backdrop behind modals and drawers.
 * Never receives TV D-Pad focus; taps outside dismiss cleanly on touch/pointer devices.
 */
fun Modifier.tvScrimDismiss(onDismiss: () -> Unit): Modifier = composed {
    val latestDismiss by rememberUpdatedState(onDismiss)
    this
        .tvSkipFocus()
        .pointerInput(Unit) {
            detectTapGestures { latestDismiss() }
        }
}

/**
 * Deterministic, race-free TV focus anchor for newly opened modals, drawers, and overlays.
 *
 * Waits for Compose layout attachment and calls `focusRequester.requestFocus()` on the first
 * available frame. Retries lightly ONLY if the FocusRequester is not yet attached (for example
 * while a Dialog window is still initializing), and stops immediately once acquired so it
 * NEVER fights or steals focus when the user presses D-Pad right after opening a menu.
 */
@Composable
fun TvModalFocusAnchor(
    focusRequester: FocusRequester,
    enabled: Boolean = true,
    vararg keys: Any?
) {
    val director = LocalTvDpadDirector.current
    LaunchedEffect(enabled, *keys) {
        if (!enabled) return@LaunchedEffect
        // Retry across initial animation frames until the target or another modal control captures focus.
        val retryDelaysMs = longArrayOf(0L, 28L, 72L, 140L, 220L)
        for (idx in retryDelaysMs.indices) {
            val waitMs = retryDelaysMs[idx]
            if (waitMs == 0L) {
                withFrameNanos { }
            } else {
                delay(waitMs)
            }
            if (idx > 0 && director?.topModalHasFocusedNode() == true) {
                break
            }
            val invoked = runCatching {
                focusRequester.requestFocus()
                true
            }.getOrDefault(false)
            if (invoked) {
                withFrameNanos { }
                // Stop early only once a focusable node in the modal actually reports focus.
                if (director == null || director.topModalHasFocusedNode()) {
                    break
                }
            }
        }
    }
}

/**
 * Keep-Alive WebView host that preserves open browser tabs & live Telegram Web streams
 * in memory while HARD-BLOCKING all focus entry, D-Pad keys, and pointer events whenever
 * another workspace tab is active.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WarmBrowserHost(
    isVisible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(if (isVisible) 0 else -20_000, 0)
                }
            }
            .graphicsLayer {
                alpha = if (isVisible) 1f else 0f
            }
            .focusProperties {
                canFocus = isVisible
                if (!isVisible) {
                    enter = { FocusRequester.Cancel }
                }
            }
            .onPreviewKeyEvent { !isVisible }
    ) {
        content()
    }
}

/**
 * Subtle non-focusable Android TV Leanback remote key legend pill bar.
 */
@Composable
fun LeanbackRemoteHintsBar(
    palette: NexusPalette,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    if (hints.isEmpty()) return
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Row(
        modifier = modifier
            .tvSkipFocus()
            .clip(RoundedCornerShape(tokens.radiusPill))
            .background(palette.cardSurfaceBase.copy(alpha = 0.80f))
            .padding(horizontal = metrics.gapLg, vertical = metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        hints.forEach { (keyCap, action) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                Text(
                    text = keyCap,
                    color = palette.accent,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(metrics.scaledDp(4f, 3f, 6f)))
                        .background(palette.accent.copy(alpha = 0.16f))
                        .padding(horizontal = metrics.gapXs, vertical = metrics.scaledDp(1f, 0.75f, 2f))
                )
                Text(
                    text = action,
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
