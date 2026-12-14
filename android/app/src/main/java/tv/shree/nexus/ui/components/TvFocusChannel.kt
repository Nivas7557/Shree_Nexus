package tv.shree.nexus.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.TreeMap

// ============================================================================
// SHREENEXUS UNIFIED ROW-MAJOR ANDROID TV D-PAD FOCUS CHANNEL ENGINE
// ============================================================================
// Architecture guarantees:
// 1. Deterministic Row-Major Traversal:
//    - Right advances within the active row; from the final item of ANY row or
//      horizontal strip, wraps cleanly to Item 0 of the next row/section.
//    - Left moves backward within the active row; from Item 0, wraps cleanly to
//      the last item of the previous row/section (NEVER leaking to Sidebar).
//    - Down / Up moves in 1 single press between rows (preserving column index
//      inside multi-row grids, or landing cleanly on Item 0 across sections).
// 2. Lazy Scroll-Ahead:
//    - Off-screen items inside LazyRow / LazyColumn / LazyVerticalGrid are
//      scrolled into composition BEFORE focus moves so every press works on click 1.
// 3. Crisp GPU Elastic Boundary Bump:
//    - Pressing past (first row, first item) or (last row, last item) stays
//      anchored and plays a snappy +/-7dp spring nudge purely inside graphicsLayer.
// 4. Back-Only Sidebar Return:
//    - Workspace containers lock directional exits (`exit = FocusRequester.Cancel`);
//      only Back returns focus from a screen's root back to the Main Sidebar.
// ============================================================================

/** Monotonically increasing trigger fired whenever user presses OK or Right on a Main Sidebar tab. */
val LocalWorkspaceEntryNonce = compositionLocalOf { 0 }

/** Root callback that returns D-Pad focus cleanly to the active tab in the Main Sidebar. */
val LocalReturnToSidebar = compositionLocalOf<() -> Unit> { {} }

/**
 * Logical descriptor for a focusable row (static strip, LazyRow shelf, or one row of a LazyVerticalGrid).
 * Allows the channel controller to know about off-screen lazy rows & items before Compose mounts them.
 */
data class TvChannelRowSpec(
    val rowId: Int,
    val itemCount: Int,
    val sectionGroup: Int = rowId,
    val scrollToItem: (suspend (colIndex: Int) -> Unit)? = null
)

/** Registered focus node inside a [TvChannelController]. */
private data class TvChannelNodeEntry(
    val requester: FocusRequester,
    val onElasticBump: (dx: Float, dy: Float) -> Unit
)

/**
 * Per-screen Row-Major TV D-Pad Focus Coordinator.
 * Manages all focusable rows, lazy scroll-ahead hooks, row-wrapping, and boundary elastic bumps.
 */
class TvChannelController(
    private val scope: CoroutineScope
) {
    private val rows = TreeMap<Int, TreeMap<Int, TvChannelNodeEntry>>()
    private val rowSpecs = TreeMap<Int, TvChannelRowSpec>()
    private var verticalScrollHook: (suspend (targetRowId: Int, targetCol: Int) -> Unit)? = null
    private var pendingMoveJob: Job? = null

    // Reactive focused coordinates for SmartTube-style elastic sibling displacement
    internal var focusedRowId by mutableIntStateOf(Int.MIN_VALUE)
        private set
    internal var focusedColIndex by mutableIntStateOf(Int.MIN_VALUE)
        private set

    // Notify channel when a registered tile gains focus so neighbors gently breathe outward
    internal fun onNodeFocusChanged(rowId: Int, colIndex: Int, focused: Boolean) {
        if (focused) {
            focusedRowId = rowId
            focusedColIndex = colIndex
        } else if (focusedRowId == rowId && focusedColIndex == colIndex) {
            focusedRowId = Int.MIN_VALUE
            focusedColIndex = Int.MIN_VALUE
        }
    }

    // Check whether two rows belong to the same grid/shelf section for vertical neighbor breathing
    internal fun isSameSectionGroup(rowA: Int, rowB: Int): Boolean {
        if (rowA == Int.MIN_VALUE || rowB == Int.MIN_VALUE) return false
        return sectionGroupForRow(rowA) == sectionGroupForRow(rowB)
    }

    // Register a mounted focusable node at (rowId, colIndex)
    internal fun registerNode(
        rowId: Int,
        colIndex: Int,
        requester: FocusRequester,
        onElasticBump: (dx: Float, dy: Float) -> Unit
    ) {
        val colMap = rows.getOrPut(rowId) { TreeMap() }
        colMap[colIndex] = TvChannelNodeEntry(requester, onElasticBump)
    }

    // Unregister a node when it scrolls off-screen or unmounts
    internal fun unregisterNode(rowId: Int, colIndex: Int, requester: FocusRequester) {
        val colMap = rows[rowId] ?: return
        if (colMap[colIndex]?.requester === requester) {
            colMap.remove(colIndex)
            if (colMap.isEmpty()) {
                rows.remove(rowId)
            }
        }
        if (focusedRowId == rowId && focusedColIndex == colIndex) {
            focusedRowId = Int.MIN_VALUE
            focusedColIndex = Int.MIN_VALUE
        }
    }

    // Replace the logical row table (call inside SideEffect/LaunchedEffect whenever list sizes change)
    fun setRowSpecs(
        specs: List<TvChannelRowSpec>,
        onScrollToRow: (suspend (targetRowId: Int, targetCol: Int) -> Unit)? = null
    ) {
        rowSpecs.clear()
        specs.forEach { spec ->
            if (spec.itemCount > 0) {
                rowSpecs[spec.rowId] = spec
            }
        }
        verticalScrollHook = onScrollToRow
    }

    // Register or update a single logical row spec dynamically
    fun upsertRowSpec(spec: TvChannelRowSpec) {
        if (spec.itemCount > 0) {
            rowSpecs[spec.rowId] = spec
        } else {
            rowSpecs.remove(spec.rowId)
        }
    }

    // Remove a logical row spec when a conditional section hides
    fun removeRowSpec(rowId: Int) {
        rowSpecs.remove(rowId)
    }

    // Build sorted union of all known logical and mounted row IDs
    private fun allSortedRowIds(): List<Int> {
        val ids = sortedSetOf<Int>()
        ids.addAll(rows.keys)
        ids.addAll(rowSpecs.keys)
        return ids.toList()
    }

    // Resolve total item count for a row (prefers logical spec count for lazy rows)
    private fun itemCountForRow(rowId: Int): Int {
        val specCount = rowSpecs[rowId]?.itemCount ?: 0
        val mountedMax = rows[rowId]?.lastKey()?.plus(1) ?: 0
        return maxOf(specCount, mountedMax)
    }

    // Resolve section group for column-affinity rules (same group = keep column, different = item 0)
    private fun sectionGroupForRow(rowId: Int): Int = rowSpecs[rowId]?.sectionGroup ?: rowId

    // Focus the very first focusable item in the screen (Row 0, Item 0), retrying lightly until mounted
    fun focusFirstItem(onFocused: (() -> Unit)? = null) {
        pendingMoveJob?.cancel()
        pendingMoveJob = scope.launch {
            val retryDelays = longArrayOf(0L, 28L, 64L, 120L)
            for (waitMs in retryDelays) {
                if (waitMs == 0L) {
                    withFrameNanos { }
                } else {
                    delay(waitMs)
                }
                val firstRowId = allSortedRowIds().firstOrNull() ?: continue
                if (focusTargetInternal(firstRowId, 0)) {
                    onFocused?.invoke()
                    break
                }
            }
        }
    }

    // Focus a specific (rowId, colIndex), automatically scrolling lazy containers if off-screen
    fun focusAt(rowId: Int, colIndex: Int) {
        pendingMoveJob?.cancel()
        pendingMoveJob = scope.launch {
            focusTargetInternal(rowId, colIndex)
        }
    }

    // Core directional router invoked from every registered node's onPreviewKeyEvent
    internal fun handleDirectionalKey(
        fromRow: Int,
        fromCol: Int,
        key: Key,
        onBoundaryBump: (dx: Float, dy: Float) -> Unit,
        onEdgeOverride: ((Key) -> Boolean)?
    ): Boolean {
        if (onEdgeOverride != null && onEdgeOverride(key)) {
            return true
        }

        val sortedRows = allSortedRowIds()
        val currentRowIdx = sortedRows.indexOf(fromRow)
        val currentCount = itemCountForRow(fromRow).coerceAtLeast(1)

        when (key) {
            Key.DirectionRight -> {
                val nextColInRow = rows[fromRow]?.higherKey(fromCol)
                    ?: if (fromCol + 1 < currentCount) fromCol + 1 else null
                if (nextColInRow != null) {
                    moveTo(fromRow, nextColInRow)
                } else {
                    val nextRowId = if (currentRowIdx >= 0 && currentRowIdx + 1 < sortedRows.size) {
                        sortedRows[currentRowIdx + 1]
                    } else {
                        null
                    }
                    if (nextRowId != null) {
                        // Wrap cleanly from end of row/strip to first item of next row/section
                        moveTo(nextRowId, 0)
                    } else {
                        // Very last item of very last row -> crisp horizontal elastic bump
                        onBoundaryBump(1f, 0f)
                    }
                }
                return true
            }

            Key.DirectionLeft -> {
                val prevColInRow = rows[fromRow]?.lowerKey(fromCol)
                    ?: if (fromCol - 1 >= 0) fromCol - 1 else null
                if (prevColInRow != null) {
                    moveTo(fromRow, prevColInRow)
                } else {
                    val prevRowId = if (currentRowIdx > 0) sortedRows[currentRowIdx - 1] else null
                    if (prevRowId != null) {
                        // Wrap cleanly from item 0 back to the last item of the previous row/section
                        val prevLastCol = (itemCountForRow(prevRowId) - 1).coerceAtLeast(0)
                        moveTo(prevRowId, prevLastCol)
                    } else {
                        // Very first item of very first row -> crisp elastic stop (NEVER leak to Sidebar!)
                        onBoundaryBump(-1f, 0f)
                    }
                }
                return true
            }

            Key.DirectionDown -> {
                val nextRowId = if (currentRowIdx >= 0 && currentRowIdx + 1 < sortedRows.size) {
                    sortedRows[currentRowIdx + 1]
                } else {
                    null
                }
                if (nextRowId != null) {
                    val nextLastCol = (itemCountForRow(nextRowId) - 1).coerceAtLeast(0)
                    val targetCol = if (sectionGroupForRow(fromRow) == sectionGroupForRow(nextRowId)) {
                        fromCol.coerceIn(0, nextLastCol)
                    } else {
                        0
                    }
                    moveTo(nextRowId, targetCol)
                } else {
                    // Bottom-most row -> crisp vertical elastic bump
                    onBoundaryBump(0f, 1f)
                }
                return true
            }

            Key.DirectionUp -> {
                val prevRowId = if (currentRowIdx > 0) sortedRows[currentRowIdx - 1] else null
                if (prevRowId != null) {
                    val prevLastCol = (itemCountForRow(prevRowId) - 1).coerceAtLeast(0)
                    val targetCol = if (sectionGroupForRow(fromRow) == sectionGroupForRow(prevRowId)) {
                        fromCol.coerceIn(0, prevLastCol)
                    } else {
                        0
                    }
                    moveTo(prevRowId, targetCol)
                } else {
                    // Top-most row -> crisp vertical elastic bump
                    onBoundaryBump(0f, -1f)
                }
                return true
            }

            else -> return false
        }
    }

    // Immediate zero-latency focus transfer when mounted, or coroutine scroll-ahead when off-screen
    private fun moveTo(targetRowId: Int, targetCol: Int) {
        val directNode = rows[targetRowId]?.get(targetCol)
        if (directNode != null) {
            val ok = runCatching {
                directNode.requester.requestFocus()
                true
            }.getOrDefault(false)
            if (ok) {
                // Ensure lazy containers still scroll smoothly if the focused item is near the viewport edge
                val rowScroll = rowSpecs[targetRowId]?.scrollToItem
                val vScroll = verticalScrollHook
                if (rowScroll != null || vScroll != null) {
                    pendingMoveJob?.cancel()
                    pendingMoveJob = scope.launch {
                        runCatching { vScroll?.invoke(targetRowId, targetCol) }
                        runCatching { rowScroll?.invoke(targetCol) }
                    }
                }
                return
            }
        }
        pendingMoveJob?.cancel()
        pendingMoveJob = scope.launch {
            focusTargetInternal(targetRowId, targetCol)
        }
    }

    // Scroll lazy containers so target node composes, wait one frame, and acquire focus deterministically
    private suspend fun focusTargetInternal(targetRowId: Int, targetCol: Int): Boolean {
        runCatching { verticalScrollHook?.invoke(targetRowId, targetCol) }
        runCatching { rowSpecs[targetRowId]?.scrollToItem?.invoke(targetCol) }

        val retryDelays = longArrayOf(0L, 18L, 44L)
        for (waitMs in retryDelays) {
            if (waitMs == 0L) {
                withFrameNanos { }
            } else {
                delay(waitMs)
            }
            val rowMap = rows[targetRowId]
            val candidate = rowMap?.get(targetCol)
                ?: rowMap?.floorEntry(targetCol)?.value
                ?: rowMap?.firstEntry()?.value
            if (candidate != null) {
                val acquired = runCatching {
                    candidate.requester.requestFocus()
                    true
                }.getOrDefault(false)
                if (acquired) return true
            }
        }
        return false
    }
}

/** Remember a screen-scoped [TvChannelController] bound to the composable's coroutine scope. */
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
 * Constrains Up and Down exits inside the workspace while allowing Left exit
 * from the leftmost item to move naturally into the left navigation sidebar.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvWorkspaceFocusLock(enabled: Boolean = true): Modifier = this.focusProperties {
    if (enabled) {
        up = FocusRequester.Cancel
        down = FocusRequester.Cancel
    }
}

/**
 * Registers any interactive composable or text field as a deterministic node inside a [TvChannelController].
 * - Intercepts D-Pad Up/Down/Left/Right for instant row-major wrapping and single-press lazy shelf jumps.
 * - Renders a snappy +/-7dp GPU elastic edge bump purely inside `graphicsLayer` when hitting a screen boundary.
 * - Pass [externalRequester] if the caller also needs direct `requestFocus()` control (e.g., omnibox).
 */
fun Modifier.tvChannelNode(
    controller: TvChannelController,
    rowId: Int,
    colIndex: Int,
    enabled: Boolean = true,
    externalRequester: FocusRequester? = null,
    onEdgeOverride: ((Key) -> Boolean)? = null
): Modifier = composed {
    val internalRequester = remember { FocusRequester() }
    val requester = externalRequester ?: internalRequester
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val bumpPx = remember(density) { with(density) { 7.dp.toPx() } }
    val siblingPushXPx = remember(density) { with(density) { 5.dp.toPx() } }
    val siblingPushYPx = remember(density) { with(density) { 4.dp.toPx() } }

    // Dormant GPU translation animatables (0f while idle -> zero per-frame work until an edge hit)
    val elasticX = remember { Animatable(0f) }
    val elasticY = remember { Animatable(0f) }
    var bumpJob by remember { mutableStateOf<Job?>(null) }
    val latestEdgeOverride by rememberUpdatedState(onEdgeOverride)

    // Compute SmartTube-style elastic sibling displacement purely in GPU layer around the focused tile
    val fRow = controller.focusedRowId
    val fCol = controller.focusedColIndex
    val isSelfFocused = enabled && fRow == rowId && fCol == colIndex
    val targetSiblingX = if (!enabled || fRow != rowId || fCol == Int.MIN_VALUE) {
        0f
    } else {
        when (colIndex - fCol) {
            -1 -> -siblingPushXPx
            1 -> siblingPushXPx
            -2 -> -siblingPushXPx * 0.36f
            2 -> siblingPushXPx * 0.36f
            else -> 0f
        }
    }
    val targetSiblingY = if (!enabled || fRow == Int.MIN_VALUE || fRow == rowId || !controller.isSameSectionGroup(fRow, rowId)) {
        0f
    } else {
        val dRow = rowId - fRow
        val dColAbs = kotlin.math.abs(colIndex - fCol)
        when {
            dRow == -1 && dColAbs == 0 -> -siblingPushYPx
            dRow == 1 && dColAbs == 0 -> siblingPushYPx
            dRow == -1 && dColAbs == 1 -> -siblingPushYPx * 0.40f
            dRow == 1 && dColAbs == 1 -> siblingPushYPx * 0.40f
            else -> 0f
        }
    }

    val siblingShiftX by animateFloatAsState(
        targetValue = targetSiblingX,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "tvSiblingElasticX"
    )
    val siblingShiftY by animateFloatAsState(
        targetValue = targetSiblingY,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "tvSiblingElasticY"
    )

    fun triggerElasticBump(dx: Float, dy: Float) {
        bumpJob?.cancel()
        bumpJob = scope.launch {
            if (dx != 0f) {
                elasticX.animateTo(dx * bumpPx, animationSpec = tween(durationMillis = 48))
                elasticX.animateTo(0f, animationSpec = spring(dampingRatio = 0.52f, stiffness = 850f))
            }
            if (dy != 0f) {
                elasticY.animateTo(dy * bumpPx, animationSpec = tween(durationMillis = 48))
                elasticY.animateTo(0f, animationSpec = spring(dampingRatio = 0.52f, stiffness = 850f))
            }
        }
    }

    DisposableEffect(controller, rowId, colIndex, requester, enabled) {
        if (enabled) {
            controller.registerNode(rowId, colIndex, requester, ::triggerElasticBump)
        }
        onDispose {
            bumpJob?.cancel()
            controller.unregisterNode(rowId, colIndex, requester)
        }
    }

    this
        .zIndex(if (isSelfFocused) 12f else 0f)
        .graphicsLayer {
            translationX = elasticX.value + siblingShiftX
            translationY = elasticY.value + siblingShiftY
        }
        .onFocusChanged { state ->
            if (enabled) {
                controller.onNodeFocusChanged(rowId, colIndex, state.hasFocus)
            }
        }
        .focusRequester(requester)
        .onPreviewKeyEvent { event ->
            if (!enabled) return@onPreviewKeyEvent false
            val isDpad = event.key == Key.DirectionLeft ||
                event.key == Key.DirectionRight ||
                event.key == Key.DirectionUp ||
                event.key == Key.DirectionDown
            if (!isDpad) return@onPreviewKeyEvent false

            when (event.type) {
                KeyEventType.KeyDown -> {
                    // Honor custom component edge overrides (such as browser toolbar -> cursor/speed dial)
                    if (latestEdgeOverride?.invoke(event.key) == true) {
                        return@onPreviewKeyEvent true
                    }
                    // Let Jetpack Compose native 2D spatial focus move naturally across cards and shelves
                    false
                }
                else -> false
            }
        }
}
