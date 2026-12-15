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
import java.util.TreeSet
import kotlin.math.abs

// ============================================================================
// SHREENEXUS DETERMINISTIC ROW-BY-ROW ANDROID TV FOCUS ENGINE (OPTION A)
// ============================================================================
// Architecture guarantees:
// 1. Exact Row-by-Row Down / Up Traversal:
//    Every logical rowId is visited in strict ascending/descending order — right-aligned
//    action bars (VPN Tunnel, History / QR Pin / Add Site, View All / Clear, Clear All)
//    are NEVER skipped regardless of horizontal screen position.
// 2. Continuous Right (▶) Wrapping:
//    Pressing Right walks colIndex 0 -> 1 -> ... -> last in the current row, then wraps
//    seamlessly to col 0 of the next row — pressing ONLY Right traverses every single
//    focusable control on the screen without hitting dead ends.
// 3. Clean Left (◀) & Sidebar Return:
//    Pressing Left steps back colIndex -> colIndex - 1; at the leftmost item of any row,
//    pressing Left returns cleanly to the active tab in the Left Sidebar.
// 4. Lazy Scroll-Ahead:
//    Off-screen items in LazyRow / LazyColumn / LazyVerticalGrid are scrolled into view
//    automatically before focus acquisition so 1-click D-Pad never stalls at viewport edges.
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
 * Deterministic Row-by-Row TV Navigation Coordinator.
 * Handles screen entry, exact row/column D-Pad traversal, continuous Right wrap,
 * Left-edge sidebar return, and off-screen Lazy container scroll-ahead.
 */
class TvChannelController(
    private val scope: CoroutineScope
) {
    private data class LazySectionBinding(
        val rowCounts: Map<Int, Int>,
        val scrollToCell: suspend (targetRowId: Int, targetCol: Int) -> Unit
    )

    private val registeredNodes = TreeMap<Int, TreeMap<Int, FocusRequester>>()
    private val lazySections = LinkedHashMap<String, LazySectionBinding>()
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
     * Registers or updates a named Lazy section's row item counts and scroll-ahead callback.
     * Pair with [unbindLazySection] inside DisposableEffect onDispose so unmounted sub-views
     * never leave stale row declarations behind.
     */
    fun bindLazySection(
        sectionId: String,
        rowCounts: Map<Int, Int>,
        scrollToCell: suspend (targetRowId: Int, targetCol: Int) -> Unit
    ) {
        val filtered = rowCounts.filterValues { it > 0 }
        if (filtered.isEmpty()) {
            lazySections.remove(sectionId)
        } else {
            lazySections[sectionId] = LazySectionBinding(filtered, scrollToCell)
        }
    }

    fun unbindLazySection(sectionId: String) {
        lazySections.remove(sectionId)
    }

    private suspend fun scrollSectionFor(targetRowId: Int, targetCol: Int) {
        for (binding in lazySections.values) {
            if (targetRowId in binding.rowCounts) {
                binding.scrollToCell(targetRowId, targetCol)
                return
            }
        }
    }

    /** Sorted union of all active rows (mounted nodes + declared off-screen Lazy rows). */
    private fun allSortedRows(): List<Int> {
        val rows = TreeSet<Int>()
        for ((rowId, colMap) in registeredNodes) {
            if (colMap.isNotEmpty()) rows.add(rowId)
        }
        for (binding in lazySections.values) {
            for ((rowId, count) in binding.rowCounts) {
                if (count > 0) rows.add(rowId)
            }
        }
        return rows.toList()
    }

    /** Sorted union of all column indices for [rowId] (mounted + declared off-screen Lazy cols). */
    private fun allSortedCols(rowId: Int): List<Int> {
        val cols = TreeSet<Int>()
        registeredNodes[rowId]?.keys?.let { cols.addAll(it) }
        for (binding in lazySections.values) {
            val declared = binding.rowCounts[rowId] ?: 0
            for (c in 0 until declared) {
                cols.add(c)
            }
        }
        return cols.toList()
    }

    private fun firstColOf(rowId: Int): Int {
        return allSortedCols(rowId).firstOrNull() ?: 0
    }

    /**
     * Preserves column alignment when stepping vertically inside the same multi-column grid band
     * (e.g. Speed Dial rows 100..199, Video grids 200..299); otherwise lands cleanly on col 0
     * of the target section row.
     */
    private fun resolveVerticalTargetCol(fromRowId: Int, fromCol: Int, toRowId: Int): Int {
        val toCols = allSortedCols(toRowId)
        if (toCols.isEmpty()) return 0
        val sameGridBand = fromRowId in 100..499 &&
            toRowId in 100..499 &&
            (fromRowId / 100) == (toRowId / 100) &&
            toCols.size > 1
        return if (sameGridBand) {
            toCols.minByOrNull { abs(it - fromCol) } ?: toCols.first()
        } else {
            toCols.first()
        }
    }

    /**
     * Handles D-Pad Right / Left / Down / Up deterministically from ([fromRowId], [fromColIndex]).
     * Always consumes handled directional keys so Compose's raw 2D spatial finder never skips rows.
     */
    internal fun handleDpadKey(
        fromRowId: Int,
        fromColIndex: Int,
        key: Key,
        onExitLeft: () -> Unit
    ): Boolean {
        return when (key) {
            Key.DirectionRight -> {
                val cols = allSortedCols(fromRowId)
                val nextCol = cols.firstOrNull { it > fromColIndex }
                if (nextCol != null) {
                    navigateTo(fromRowId, nextCol)
                } else {
                    // End of current row -> wrap continuously to col 0 of the next row
                    val rows = allSortedRows()
                    val nextRow = rows.firstOrNull { it > fromRowId }
                    if (nextRow != null) {
                        navigateTo(nextRow, firstColOf(nextRow))
                    }
                }
                true
            }

            Key.DirectionLeft -> {
                val cols = allSortedCols(fromRowId)
                val prevCol = cols.lastOrNull { it < fromColIndex }
                if (prevCol != null) {
                    navigateTo(fromRowId, prevCol)
                } else {
                    // Leftmost item in row -> return cleanly to the Left Sidebar
                    onExitLeft()
                }
                true
            }

            Key.DirectionDown -> {
                val rows = allSortedRows()
                val nextRow = rows.firstOrNull { it > fromRowId }
                if (nextRow != null) {
                    val targetCol = resolveVerticalTargetCol(fromRowId, fromColIndex, nextRow)
                    navigateTo(nextRow, targetCol)
                }
                true
            }

            Key.DirectionUp -> {
                val rows = allSortedRows()
                val prevRow = rows.lastOrNull { it < fromRowId }
                if (prevRow != null) {
                    val targetCol = resolveVerticalTargetCol(fromRowId, fromColIndex, prevRow)
                    navigateTo(prevRow, targetCol)
                }
                true
            }

            else -> false
        }
    }

    /**
     * Moves focus to ([targetRowId], [targetCol]) with 0ms synchronous acquisition when composed,
     * or automatic Lazy scroll-ahead + frame-aligned acquisition when off-screen.
     */
    private fun navigateTo(targetRowId: Int, targetCol: Int) {
        pendingMoveJob?.cancel()
        val immediate = registeredNodes[targetRowId]?.get(targetCol)
        if (immediate != null) {
            val acquired = runCatching {
                immediate.requestFocus()
                true
            }.getOrDefault(false)
            if (acquired) return
        }

        // Target is off-screen inside a Lazy container (or still attaching): scroll first, then focus
        pendingMoveJob = scope.launch {
            runCatching { scrollSectionFor(targetRowId, targetCol) }
            val retryDelays = longArrayOf(0L, 16L, 40L, 84L)
            for (waitMs in retryDelays) {
                if (waitMs == 0L) withFrameNanos { } else delay(waitMs)
                val requester = registeredNodes[targetRowId]?.get(targetCol)
                    ?: registeredNodes[targetRowId]?.firstEntry()?.value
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
     * Focus a specific (rowId, colIndex) immediately if registered, or scroll into view if Lazy.
     */
    fun focusAt(rowId: Int, colIndex: Int) {
        val requester = registeredNodes[rowId]?.get(colIndex)
            ?: registeredNodes[rowId]?.firstEntry()?.value
        if (requester != null) {
            runCatching { requester.requestFocus() }
        } else {
            navigateTo(rowId, colIndex)
        }
    }

    /**
     * Focus a specific (rowId, colIndex) after the next composition frame (ideal when an inline
     * bar opens or unmounts so D-Pad focus never drops).
     */
    fun focusAtDeferred(rowId: Int, colIndex: Int) {
        pendingMoveJob?.cancel()
        pendingMoveJob = scope.launch {
            runCatching { scrollSectionFor(rowId, colIndex) }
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
 * Lifecycle-safe Lazy section binder: registers off-screen Lazy row counts & scroll-ahead handler
 * while composed and automatically unregisters on dispose so unmounted sub-views leave zero stale rows.
 */
@Composable
fun TvChannelLazySectionEffect(
    controller: TvChannelController,
    sectionId: String,
    rowCounts: Map<Int, Int>,
    scrollToCell: suspend (targetRowId: Int, targetCol: Int) -> Unit
) {
    val latestScroll by rememberUpdatedState(scrollToCell)
    DisposableEffect(controller, sectionId, rowCounts) {
        controller.bindLazySection(
            sectionId = sectionId,
            rowCounts = rowCounts,
            scrollToCell = { rowId, col -> latestScroll(rowId, col) }
        )
        onDispose {
            controller.unbindLazySection(sectionId)
        }
    }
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
 * while allowing Left exit from the leftmost item to move cleanly into the left navigation sidebar.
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
 * Registers an interactive composable at deterministic coordinates ([rowId], [colIndex])
 * with the TV focus coordinator and routes D-Pad arrow keys strictly row-by-row with
 * continuous Right-wrap and Left-edge Sidebar return.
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
    val returnToSidebar = LocalReturnToSidebar.current
    val internalRequester = remember { FocusRequester() }
    val requester = externalRequester ?: localDisplayRequester ?: internalRequester
    val shouldAttachRequester = localDisplayRequester == null
    var isSelfFocused by remember { mutableStateOf(false) }
    val latestEdgeOverride by rememberUpdatedState(onEdgeOverride)
    val latestReturnToSidebar by rememberUpdatedState(returnToSidebar)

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
            if (!enabled || event.type != KeyEventType.KeyDown) {
                return@onPreviewKeyEvent false
            }
            if (latestEdgeOverride?.invoke(event.key) == true) {
                return@onPreviewKeyEvent true
            }
            controller.handleDpadKey(
                fromRowId = rowId,
                fromColIndex = colIndex,
                key = event.key,
                onExitLeft = { latestReturnToSidebar() }
            )
        }
}
