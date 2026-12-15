package tv.shree.nexus.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.TreeMap

// ============================================================================
// SHREENEXUS UNIFIED NATIVE ANDROID TV & GOOGLE TV FOCUS ENGINE
// ============================================================================
// Architecture principles:
// 1. Pure Compose Native 2D Spatial Focus:
//    Zero artificial coordinate hacking, zero bounding-box GPU distortions.
//    Compose calculates nearest-neighbor geometrically across cards, grids, and shelves.
// 2. Structured Hierarchy with Focus Groups:
//    Toolbars, Action Bars, and Shelves use focusGroup() for clean logical grouping.
// 3. Reliable Screen Entry:
//    When entering workspace from the Left Sidebar, focus lands deterministically on
//    the active screen's first focus target without racing.
// 4. Safe Boundaries:
//    tvWorkspaceFocusLock constrains Up and Down exits inside workspace while allowing
//    Left to naturally exit to the Left Sidebar, and Back key returns to sidebar root.
// ============================================================================

/** Monotonically increasing trigger fired whenever user presses OK or Right on a Main Sidebar tab. */
val LocalWorkspaceEntryNonce = compositionLocalOf { 0 }

/** Root callback that returns D-Pad focus cleanly to the active tab in the Main Sidebar. */
val LocalReturnToSidebar = compositionLocalOf<() -> Unit> { {} }

/**
 * Ambient FocusRequester provided by [TvGlassTextField] to inner [tvChannelNode] modifiers,
 * ensuring both the text input shell and the TV channel coordinator share the exact same
 * FocusRequester instance with ZERO duplicate .focusRequester() attachments.
 */
val LocalTvInputDisplayRequester = compositionLocalOf<FocusRequester?> { null }

/**
 * Clean TV Navigation Coordinator.
 * Manages deterministic screen-entry focus and uniquely addressed focus nodes cleanly.
 */
class TvChannelController(
    private val scope: CoroutineScope
) {
    private val registeredNodes = TreeMap<Int, TreeMap<Int, FocusRequester>>()
    private var pendingMoveJob: Job? = null

    internal var focusedRowId by mutableIntStateOf(Int.MIN_VALUE)
        private set
    internal var focusedColIndex by mutableIntStateOf(Int.MIN_VALUE)
        private set

    internal fun onNodeFocusChanged(rowId: Int, colIndex: Int, focused: Boolean) {
        if (focused) {
            focusedRowId = rowId
            focusedColIndex = colIndex
        } else if (focusedRowId == rowId && focusedColIndex == colIndex) {
            focusedRowId = Int.MIN_VALUE
            focusedColIndex = Int.MIN_VALUE
        }
    }

    internal fun registerNode(
        rowId: Int,
        colIndex: Int,
        requester: FocusRequester
    ) {
        val colMap = registeredNodes.getOrPut(rowId) { TreeMap() }
        colMap[colIndex] = requester
    }

    internal fun unregisterNode(rowId: Int, colIndex: Int, requester: FocusRequester) {
        val colMap = registeredNodes[rowId] ?: return
        if (colMap[colIndex] === requester) {
            colMap.remove(colIndex)
            if (colMap.isEmpty()) {
                registeredNodes.remove(rowId)
            }
        }
        if (focusedRowId == rowId && focusedColIndex == colIndex) {
            focusedRowId = Int.MIN_VALUE
            focusedColIndex = Int.MIN_VALUE
        }
    }

    /**
     * Focus the primary focusable item on the screen (Row 0, Item 0 or first registered node).
     */
    fun focusFirstItem(onFocused: (() -> Unit)? = null) {
        pendingMoveJob?.cancel()
        pendingMoveJob = scope.launch {
            val retryDelays = longArrayOf(0L, 24L, 60L, 120L)
            for (waitMs in retryDelays) {
                if (waitMs == 0L) {
                    withFrameNanos { }
                } else {
                    delay(waitMs)
                }
                val firstRowMap = registeredNodes.firstEntry()?.value
                val firstRequester = firstRowMap?.firstEntry()?.value
                if (firstRequester != null) {
                    val acquired = runCatching {
                        firstRequester.requestFocus()
                        true
                    }.getOrDefault(false)
                    if (acquired) {
                        onFocused?.invoke()
                        break
                    }
                }
            }
        }
    }

    /**
     * Focus a specific (rowId, colIndex) immediately if registered.
     */
    fun focusAt(rowId: Int, colIndex: Int) {
        val requester = registeredNodes[rowId]?.get(colIndex)
            ?: registeredNodes[rowId]?.firstEntry()?.value
            ?: registeredNodes.firstEntry()?.value?.firstEntry()?.value
        if (requester != null) {
            runCatching { requester.requestFocus() }
        }
    }

    /**
     * Focus a specific (rowId, colIndex) after the next composition frame (ideal when an inline
     * bar opens or unmounts so D-Pad focus never drops).
     */
    fun focusAtDeferred(rowId: Int, colIndex: Int) {
        pendingMoveJob?.cancel()
        pendingMoveJob = scope.launch {
            val retryDelays = longArrayOf(0L, 24L, 64L)
            for (waitMs in retryDelays) {
                if (waitMs == 0L) withFrameNanos { } else delay(waitMs)
                val requester = registeredNodes[rowId]?.get(colIndex)
                    ?: registeredNodes[rowId]?.firstEntry()?.value
                if (requester != null) {
                    val acquired = runCatching {
                        requester.requestFocus()
                        true
                    }.getOrDefault(false)
                    if (acquired) break
                }
            }
        }
    }
}

/** Remember a screen-scoped [TvChannelController]. */
@Composable
fun rememberTvChannelController(): TvChannelController {
    val scope = rememberCoroutineScope()
    return remember(scope) { TvChannelController(scope) }
}

/**
 * Automatically focuses Item 0 of the active screen whenever the user enters the workspace
 * by pressing OK or Right on any Main Sidebar tab.
 */
@Composable
fun TvWorkspaceEntryFocusEffect(
    controller: TvChannelController,
    isScreenActive: Boolean,
    enabled: Boolean = true,
    onEnterOverride: (() -> Boolean)? = null
) {
    val entryNonce = LocalWorkspaceEntryNonce.current
    var lastHandledNonce by remember { mutableIntStateOf(0) }
    val latestOverride by rememberUpdatedState(onEnterOverride)

    LaunchedEffect(isScreenActive, entryNonce, enabled) {
        if (!isScreenActive || !enabled) return@LaunchedEffect
        if (entryNonce > 0 && entryNonce != lastHandledNonce) {
            lastHandledNonce = entryNonce
            withFrameNanos { }
            val handledExternally = latestOverride?.invoke() ?: false
            if (!handledExternally) {
                controller.focusFirstItem()
            }
        }
    }
}

/**
 * TV workspace container focus boundaries:
 * Encloses the workspace within a cohesive focus group and constrains Up and Down exits
 * while allowing Left exit from the leftmost item to move naturally into the left navigation sidebar.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvWorkspaceFocusLock(enabled: Boolean = true): Modifier = this
    .focusProperties {
        if (enabled) {
            exit = { direction ->
                if (direction == FocusDirection.Up || direction == FocusDirection.Down) {
                    FocusRequester.Cancel
                } else {
                    FocusRequester.Default
                }
            }
        }
    }
    .focusGroup()

/**
 * Registers an interactive composable with the TV focus coordinator without distorting bounding boxes.
 * Gives Jetpack Compose full control over native 2D spatial focus.
 */
fun Modifier.tvChannelNode(
    controller: TvChannelController,
    rowId: Int,
    colIndex: Int,
    enabled: Boolean = true,
    externalRequester: FocusRequester? = null,
    onEdgeOverride: ((Key) -> Boolean)? = null
): Modifier = composed {
    val localDisplayRequester = LocalTvInputDisplayRequester.current
    val internalRequester = remember { FocusRequester() }
    val requester = externalRequester ?: localDisplayRequester ?: internalRequester
    val shouldAttachRequester = localDisplayRequester == null
    var isSelfFocused by remember { mutableStateOf(false) }
    val latestEdgeOverride by rememberUpdatedState(onEdgeOverride)

    DisposableEffect(controller, rowId, colIndex, requester, enabled) {
        if (enabled) {
            controller.registerNode(rowId, colIndex, requester)
        }
        onDispose {
            controller.unregisterNode(rowId, colIndex, requester)
        }
    }

    val mod = this
        .zIndex(if (isSelfFocused) 5f else 0f)
        .onFocusChanged { state ->
            isSelfFocused = state.hasFocus
            if (enabled) {
                controller.onNodeFocusChanged(rowId, colIndex, state.hasFocus)
            }
        }
    (if (shouldAttachRequester) mod.focusRequester(requester) else mod)
        .onPreviewKeyEvent { event ->
            if (!enabled) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown && latestEdgeOverride != null) {
                latestEdgeOverride?.invoke(event.key) == true
            } else {
                false
            }
        }
}
