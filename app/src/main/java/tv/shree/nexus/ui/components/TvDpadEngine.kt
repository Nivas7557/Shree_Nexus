package tv.shree.nexus.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.modifier.modifierLocalConsumer
import androidx.compose.ui.modifier.modifierLocalOf
import androidx.compose.ui.modifier.modifierLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

// ============================================================================
// SHREENEXUS CENTRALIZED ZERO-HARDCODE DYNAMIC ANDROID TV D-PAD ENGINE
// ============================================================================
// Single source of truth for ALL Android TV D-Pad navigation across the entire app:
// workspaces, split panes, side panels, sub-panels, popups, dialogs, and overlays.
//
// Core Guarantees:
// 1. ZERO Hardcoded Row/Column IDs & ZERO View Recreation:
//    Every interactive control automatically reports its live screen bounds via
//    onGloballyPositioned into its active TvDpadLayer. Dynamic rows & left-to-right
//    columns are computed on-demand from live geometry (overlap + Y-band clustering)
//    so right-aligned rows (VPN Tunnel, History/QR/Add Site, View All/Clear, Clear All)
//    are ALWAYS distinct rows and NEVER skipped.
// 2. Option 1 Reverse Wrap + Continuous Right Traversal:
//    - Right (▶): steps col -> col + 1, auto-scrolls horizontal LazyRows, then wraps
//      smoothly to (row + 1, 0), auto-scrolls vertical containers, and triggers Elastic
//      Bounce at the true end.
//    - Left (◀): steps col -> col - 1, auto-scrolls horizontal LazyRows backward, then
//      reverse-wraps to (row - 1, dynamicLastCol) without any hardcoded column counts,
//      and at true (0, 0) exits cleanly to the Left Sidebar (or Elastic Bounce in modals).
//    - Down (▼) / Up (▲): steps strictly row-by-row (never skipping any row), preserving
//      nearest horizontal column alignment inside grids and auto-scrolling off-screen rows.
// 3. Automatic Layer Stack for Popups, Drawers & Sub-Panels:
//    Opening any modal pushes a fresh TvDpadLayer onto TvDpadDirector (saving background
//    focus without destroying views). Closing pops it and automatically restores focus to
//    the exact previously focused control underneath.
// 4. Tactile GPU Elastic Bounce:
//    Hitting a true boundary plays a smooth spring nudge directly in graphicsLayer with
//    zero recomposition and zero layout passes.
// ============================================================================

enum class TvDpadDirection {
    RIGHT,
    LEFT,
    DOWN,
    UP
}

// 64ms repeat gate lets each 56ms smooth scroll-ahead finish before the next held repeat fires
internal const val DPAD_REPEAT_MIN_INTERVAL_MS = 64L

/**
 * Throttles held D-Pad repeat KeyDown events so fast remote repeats never outpace
 * Compose LazyRow / LazyColumn item recycling on 1 GB Android TV hardware.
 */
internal fun shouldThrottleRepeatDpadKey(
    repeatCount: Int,
    nowMs: Long,
    lastDispatchMs: Long,
    minIntervalMs: Long = DPAD_REPEAT_MIN_INTERVAL_MS
): Boolean = repeatCount > 0 && lastDispatchMs > 0L && (nowMs - lastDispatchMs) < minIntervalMs

/** Monotonically increasing trigger fired whenever user presses OK or Right on any Main Sidebar tab. */
val LocalWorkspaceEntryNonce = compositionLocalOf { 0 }

/** Root callback that returns D-Pad focus cleanly to the active tab in the Main Sidebar. */
val LocalReturnToSidebar = compositionLocalOf<() -> Unit> { {} }

/**
 * Ambient FocusRequester provided by [TvGlassTextField] to inner [tvInteractive] / [tvDpadNode]
 * modifiers so the input shell and centralized D-Pad engine share one FocusRequester instance.
 */
val LocalTvInputDisplayRequester = compositionLocalOf<FocusRequester?> { null }

/** Root Layer Stack Director provided at MainActivity root and inherited by all screens & Dialogs. */
val LocalTvDpadDirector = compositionLocalOf<TvDpadDirector?> { null }

/**
 * Coordinates intentional workspace-to-sidebar focus returns so [tvWorkspaceFocusLock]
 * never blocks [LocalReturnToSidebar], Back, or Menu focus transfers in Compose 1.7+.
 */
class TvWorkspaceFocusGate {
    var allowSidebarExitOnce: Boolean = false
}

val LocalTvWorkspaceFocusGate = compositionLocalOf<TvWorkspaceFocusGate?> { null }

/** Ambient ModifierLocal carrying the active [TvDpadLayer] down to all descendant focusable items. */
@OptIn(ExperimentalComposeUiApi::class)
val ModifierLocalTvDpadLayer = modifierLocalOf<TvDpadLayer?> { null }

/** Ambient ModifierLocals tracking the exact enclosing vertical and horizontal scroll containers. */
@OptIn(ExperimentalComposeUiApi::class)
internal val ModifierLocalTvDpadVerticalScroll = modifierLocalOf<TvDpadScrollContainerEntry?> { null }

@OptIn(ExperimentalComposeUiApi::class)
internal val ModifierLocalTvDpadHorizontalScroll = modifierLocalOf<TvDpadScrollContainerEntry?> { null }

@OptIn(ExperimentalComposeUiApi::class)
internal val ModifierLocalTvDpadDirections = modifierLocalOf<TvDpadExplicitDirections?> { null }

internal class TvDpadExplicitDirections(
    var up: FocusRequester? = null,
    var down: FocusRequester? = null,
    var left: FocusRequester? = null,
    var right: FocusRequester? = null
)

private val globalDpadNodeIdGen = AtomicLong(1L)
private val globalScrollContainerIdGen = AtomicLong(1L)

internal class TvDpadNodeEntry(
    val id: Long = globalDpadNodeIdGen.getAndIncrement(),
    val requester: FocusRequester
) {
    var bounds: Rect = Rect.Zero
    var isVisible: Boolean = false
    var isEnabled: Boolean = true
    var isFocused: Boolean = false
    var consumeHorizontal: Boolean = true
    var verticalScrollContainer: TvDpadScrollContainerEntry? = null
    var horizontalScrollContainer: TvDpadScrollContainerEntry? = null
    var onElasticBump: ((TvDpadDirection) -> Unit)? = null
    var onEdgeOverride: ((Key) -> Boolean)? = null
    var explicitDirections: TvDpadExplicitDirections? = null
}

internal class TvDpadScrollContainerEntry(
    val id: Long = globalScrollContainerIdGen.getAndIncrement(),
    val isVertical: Boolean,
    val canScrollForward: () -> Boolean,
    val canScrollBackward: () -> Boolean,
    val scrollByPx: suspend (deltaPx: Float) -> Unit
) {
    var bounds: Rect = Rect.Zero
}

/**
 * App-wide Layer Stack Coordinator.
 * Tracks open modal/drawer/popup layers above the active workspace so dismissing any overlay
 * automatically restores D-Pad focus to the exact item previously focused underneath.
 */
class TvDpadDirector {
    // Compose-observable modal stack so covered workspaces and dialogs recompose immediately.
    private val modalStack = mutableStateListOf<TvDpadLayer>()
    private var activeWorkspaceLayer: TvDpadLayer? = null

    // Synchronizes active flags so only the topmost modal (or workspace when no modal is open) handles D-Pad keys.
    private fun syncLayerActiveStates() {
        val topModal = modalStack.lastOrNull()
        activeWorkspaceLayer?.setEffectiveActive(topModal == null)
        for (i in modalStack.indices) {
            val modal = modalStack[i]
            modal.setEffectiveActive(modal === topModal)
        }
    }

    // Tracks the active screen workspace layer for automatic focus restoration.
    fun setActiveWorkspace(layer: TvDpadLayer) {
        if (activeWorkspaceLayer !== layer) {
            activeWorkspaceLayer?.setEffectiveActive(false)
            activeWorkspaceLayer = layer
        }
        syncLayerActiveStates()
    }

    // Detaches the workspace layer when the screen unmounts or becomes inactive.
    fun clearActiveWorkspace(layer: TvDpadLayer) {
        if (activeWorkspaceLayer === layer) {
            activeWorkspaceLayer?.setEffectiveActive(false)
            activeWorkspaceLayer = null
        }
        syncLayerActiveStates()
    }

    // Pushes a new popup/modal layer onto the top of the D-Pad focus stack and pauses everything beneath it.
    fun pushModalLayer(layer: TvDpadLayer) {
        if (modalStack.lastOrNull() !== layer) {
            modalStack.remove(layer)
            modalStack.add(layer)
        }
        syncLayerActiveStates()
    }

    // Pops a closed modal layer, re-activates the underlying layer immediately, and restores focus if it was on top.
    fun popModalLayer(layer: TvDpadLayer, restoreUnderlyingFocus: Boolean = true) {
        val wasTop = modalStack.lastOrNull() === layer
        val removed = modalStack.remove(layer)
        layer.setEffectiveActive(false)
        syncLayerActiveStates()
        if (removed && wasTop && restoreUnderlyingFocus) {
            val targetLayer = modalStack.lastOrNull() ?: activeWorkspaceLayer
            targetLayer?.restoreLastOrFirstFocus()
        }
    }

    // Returns true when any node in the active workspace layer currently owns focus.
    fun hasActiveWorkspaceFocus(): Boolean = activeWorkspaceLayer?.hasFocusedNode() == true

    // Returns true when any popup, drawer, or modal layer is open above workspaces.
    fun hasOpenModal(): Boolean = modalStack.isNotEmpty()

    // Returns the currently active topmost modal layer, or null if none is open.
    fun topModalLayer(): TvDpadLayer? = modalStack.lastOrNull()

    // Checks whether any node inside the topmost modal layer already owns D-Pad focus.
    fun topModalHasFocusedNode(): Boolean = modalStack.lastOrNull()?.hasFocusedNode() == true

    // Returns true when the given modal layer is currently the topmost active modal.
    fun isTopModal(layer: TvDpadLayer): Boolean = modalStack.lastOrNull() === layer

    // Returns true when the layer is the topmost modal or a linked sub-pane belonging to the topmost modal.
    fun isTopOrDescendantOfTopModal(layer: TvDpadLayer): Boolean {
        val top = modalStack.lastOrNull() ?: return false
        return layer === top || layer.rootLayer() === top
    }

    // Compact telemetry string recorded if Android TV focus guard intercepts a detached Lazy child.
    fun debugFocusState(): String {
        val ws = activeWorkspaceLayer
        val wsSummary = if (ws == null) {
            "workspace=none"
        } else {
            "workspace=${ws.layerId}(nodes=${ws.nodeCount()},focused=${ws.hasFocusedNode()},active=${ws.isActive})"
        }
        val modalSummary = if (modalStack.isEmpty()) {
            "modals=none"
        } else {
            "modals=" + modalStack.joinToString(">") { "${it.layerId}(${it.nodeCount()},active=${it.isActive})" }
        }
        return "$wsSummary; $modalSummary"
    }
}

/**
 * Dynamic, frame-aware D-Pad focus layer for one screen, split pane, side panel, drawer, or popup.
 * Never hardcodes row or column counts — clusters mounted items dynamically from live geometry.
 */
class TvDpadLayer(
    val layerId: String,
    private val scope: CoroutineScope,
    private val rowTolerancePx: Float
) {
    // True when the host composable considers this layer enabled (independent of modal stack pausing).
    internal var hostEnabled: Boolean = true
    var isActive: Boolean = true
    var exitLeftToSidebar: Boolean = false
    var wrapRightToNextRow: Boolean = true
    var onExitLeft: (() -> Unit)? = null
    var onEdgeOverflow: ((TvDpadDirection) -> Boolean)? = null
    // Preferred sub-pane to receive focus first when this layer acts as a multi-pane container.
    var preferredInitialLayer: TvDpadLayer? = null
    internal var parentLayer: TvDpadLayer? = null
    internal var lastActiveSubLayer: TvDpadLayer? = null

    private val nodes = LinkedHashMap<Long, TvDpadNodeEntry>()
    private val scrollContainers = LinkedHashMap<Long, TvDpadScrollContainerEntry>()
    internal val linkedLayers = LinkedHashSet<TvDpadLayer>()
    private var lastFocusedNodeId: Long? = null
    private var lastFocusedWasSelf: Boolean = true
    private var pendingFocusJob: Job? = null

    // Walks up the parent chain safely (cycle-guarded) to find the owning root modal or workspace layer.
    internal fun rootLayer(): TvDpadLayer {
        var current: TvDpadLayer = this
        var guard = 0
        while (guard < 16) {
            val next = current.parentLayer ?: return current
            if (next === this) return current
            current = next
            guard++
        }
        return current
    }

    // Updates effective active state for this layer and propagates modal pause/resume to all linked sub-panes.
    internal fun setEffectiveActive(allowedByDirector: Boolean) {
        val nextActive = hostEnabled && allowedByDirector
        isActive = nextActive
        val visited = HashSet<TvDpadLayer>()
        visited.add(this)
        propagateActiveToSubLayers(nextActive, visited)
    }

    private fun propagateActiveToSubLayers(parentAllowed: Boolean, visited: MutableSet<TvDpadLayer>) {
        for (sub in linkedLayers) {
            if (!visited.add(sub)) continue
            val subAllowed = parentAllowed && sub.hostEnabled
            sub.isActive = subAllowed
            sub.propagateActiveToSubLayers(subAllowed, visited)
        }
    }

    // Links a child pane layer under this container so pausing, restoring, and focus lookups stay coordinated.
    internal fun linkSubLayer(sub: TvDpadLayer) {
        if (sub === this) return
        sub.parentLayer = this
        linkedLayers.add(sub)
        sub.setEffectiveActive(isActive)
    }

    // Unlinks a child pane layer and clears dangling parent/last-active pointers.
    internal fun unlinkSubLayer(sub: TvDpadLayer) {
        linkedLayers.remove(sub)
        if (sub.parentLayer === this) {
            sub.parentLayer = null
        }
        if (lastActiveSubLayer === sub) {
            lastActiveSubLayer = null
            lastFocusedWasSelf = true
        }
    }

    internal fun registerNode(entry: TvDpadNodeEntry) {
        nodes[entry.id] = entry
    }

    internal fun unregisterNode(entry: TvDpadNodeEntry) {
        nodes.remove(entry.id)
    }

    internal fun registerScrollContainer(entry: TvDpadScrollContainerEntry) {
        scrollContainers[entry.id] = entry
    }

    internal fun unregisterScrollContainer(entry: TvDpadScrollContainerEntry) {
        scrollContainers.remove(entry.id)
    }

    // Bubbles child-pane focus history upward so dismissing a nested modal restores the exact pane & control.
    private fun onChildLayerFocused(sub: TvDpadLayer, visited: MutableSet<TvDpadLayer> = HashSet()) {
        if (!visited.add(this)) return
        lastActiveSubLayer = sub
        lastFocusedWasSelf = false
        parentLayer?.onChildLayerFocused(this, visited)
    }

    // Records live focus changes and keeps parent container memory synchronized with the focused node.
    internal fun onNodeFocusChanged(entry: TvDpadNodeEntry, focused: Boolean) {
        entry.isFocused = focused
        if (focused) {
            lastFocusedNodeId = entry.id
            lastFocusedWasSelf = true
            parentLayer?.onChildLayerFocused(this)
        }
    }

    /**
     * Dynamically builds visual rows sorted top-to-bottom and items within each row sorted
     * left-to-right based on live boundsInRoot(). Zero hardcoded row/col IDs.
     * Filters out unfocused items clipped outside their enclosing scroll container so scrolled
     * children never sort above fixed headers like the browser toolbar or tab strip.
     */
    internal fun computeDynamicRows(): List<List<TvDpadNodeEntry>> {
        val candidates = nodes.values.filter { node ->
            if (!node.isEnabled || !node.isVisible ||
                node.bounds.width <= 1f || node.bounds.height <= 1f ||
                node.bounds.right <= -400f || node.bounds.bottom <= -400f
            ) {
                return@filter false
            }
            if (!node.isFocused) {
                val vc = node.verticalScrollContainer
                if (vc != null && vc.bounds.height > 1f) {
                    val cy = node.bounds.center.y
                    if (cy < vc.bounds.top - 2f || cy > vc.bounds.bottom + 2f) {
                        return@filter false
                    }
                }
                val hc = node.horizontalScrollContainer
                if (hc != null && hc.bounds.width > 1f) {
                    val cx = node.bounds.center.x
                    if (cx < hc.bounds.left - 2f || cx > hc.bounds.right + 2f) {
                        return@filter false
                    }
                }
            }
            true
        }
        if (candidates.isEmpty()) return emptyList()

        // Clamp a focused node's sort Y inside its vertical scroll viewport so it never sorts above fixed headers
        fun sortY(node: TvDpadNodeEntry): Float {
            val vc = node.verticalScrollContainer
            return if (vc != null && vc.bounds.height > 2f) {
                node.bounds.center.y.coerceIn(vc.bounds.top + 1f, vc.bounds.bottom - 1f)
            } else {
                node.bounds.center.y
            }
        }

        val sortedByY = candidates.sortedWith(
            compareBy<TvDpadNodeEntry>({ sortY(it) }, { it.bounds.center.x })
        )

        data class RowBucket(
            var minTop: Float,
            var maxBottom: Float,
            var sumCenterY: Float,
            val items: MutableList<TvDpadNodeEntry>
        ) {
            val avgCenterY: Float get() = sumCenterY / items.size.coerceAtLeast(1)
        }

        val buckets = ArrayList<RowBucket>()
        for (item in sortedByY) {
            val b = item.bounds
            val current = buckets.lastOrNull()
            if (current != null && belongsToSameRow(current.minTop, current.maxBottom, current.avgCenterY, b)) {
                current.items.add(item)
                current.minTop = minOf(current.minTop, b.top)
                current.maxBottom = maxOf(current.maxBottom, b.bottom)
                current.sumCenterY += sortY(item)
            } else {
                buckets.add(
                    RowBucket(
                        minTop = b.top,
                        maxBottom = b.bottom,
                        sumCenterY = sortY(item),
                        items = mutableListOf(item)
                    )
                )
            }
        }

        return buckets.map { bucket ->
            bucket.items.sortedWith(
                compareBy<TvDpadNodeEntry>({ it.bounds.center.x }, { it.bounds.left })
            )
        }
    }

    private fun belongsToSameRow(
        rowTop: Float,
        rowBottom: Float,
        rowCenterY: Float,
        candidate: Rect
    ): Boolean {
        val overlapY = minOf(rowBottom, candidate.bottom) - maxOf(rowTop, candidate.top)
        val shorterH = minOf(rowBottom - rowTop, candidate.height).coerceAtLeast(1f)
        if (overlapY >= shorterH * 0.48f) return true
        return abs(candidate.center.y - rowCenterY) <= rowTolerancePx
    }

    private fun findEnclosingContainer(
        node: TvDpadNodeEntry,
        isVertical: Boolean
    ): TvDpadScrollContainerEntry? {
        val explicit = if (isVertical) node.verticalScrollContainer else node.horizontalScrollContainer
        if (explicit != null && explicit.bounds.width > 1f && explicit.bounds.height > 1f) {
            return explicit
        }
        val cx = node.bounds.center.x
        val cy = node.bounds.center.y
        return scrollContainers.values
            .filter { c ->
                c.isVertical == isVertical &&
                    c.bounds.width > 1f &&
                    c.bounds.height > 1f &&
                    cx >= c.bounds.left - 8f &&
                    cx <= c.bounds.right + 8f &&
                    cy >= c.bounds.top - 8f &&
                    cy <= c.bounds.bottom + 8f
            }
            .minByOrNull { it.bounds.width * it.bounds.height }
    }

    private fun findVerticalContainerForDirection(
        node: TvDpadNodeEntry,
        forward: Boolean
    ): TvDpadScrollContainerEntry? {
        // First prefer the vertical scroll container enclosing the current node
        val enclosing = findEnclosingContainer(node, isVertical = true)
        if (enclosing != null && if (forward) enclosing.canScrollForward() else enclosing.canScrollBackward()) {
            return enclosing
        }
        // Fallback: only consider vertical containers positioned in the travel direction (never scroll a grid below Row 0 on Up/Left!)
        return scrollContainers.values
            .filter { c ->
                val inDirection = if (forward) {
                    c.bounds.top >= node.bounds.bottom - 24f
                } else {
                    c.bounds.bottom <= node.bounds.top + 24f
                }
                c.isVertical &&
                    c.bounds.width > 1f &&
                    c.bounds.height > 1f &&
                    inDirection &&
                    if (forward) c.canScrollForward() else c.canScrollBackward()
            }
            .minByOrNull { abs(it.bounds.center.y - node.bounds.center.y) }
    }

    private fun locateNode(
        rows: List<List<TvDpadNodeEntry>>,
        nodeId: Long
    ): Pair<Int, Int>? {
        for (r in rows.indices) {
            val row = rows[r]
            for (c in row.indices) {
                if (row[c].id == nodeId) return r to c
            }
        }
        return null
    }

    private fun requestNodeFocus(target: TvDpadNodeEntry): Boolean {
        val invoked = runCatching {
            target.requester.requestFocus()
            true
        }.getOrDefault(false)
        return invoked && target.isFocused
    }

    private fun requestRowFocus(
        row: List<TvDpadNodeEntry>,
        preferredFrom: TvDpadNodeEntry? = null,
        reverseOrder: Boolean = false
    ): Boolean {
        val ordered = when {
            preferredFrom != null -> row.sortedBy { abs(it.bounds.center.x - preferredFrom.bounds.center.x) }
            reverseOrder -> row.asReversed()
            else -> row
        }
        for (candidate in ordered) {
            if (requestNodeFocus(candidate)) return true
        }
        return false
    }

    // Recursively locates a registered node matching the given FocusRequester across this layer and linked panes.
    private fun findRegisteredNode(
        requester: FocusRequester,
        visited: MutableSet<TvDpadLayer> = HashSet()
    ): TvDpadNodeEntry? {
        if (!visited.add(this)) return null
        nodes.values.firstOrNull { it.requester === requester }?.let { return it }
        for (sub in linkedLayers) {
            sub.findRegisteredNode(requester, visited)?.let { return it }
        }
        return null
    }

    private fun requestExplicitTargetFocus(
        fromNode: TvDpadNodeEntry,
        target: FocusRequester
    ): Boolean {
        val registered = findRegisteredNode(target)
        if (registered != null) {
            if (!registered.isEnabled || !registered.isVisible) return false
            return requestNodeFocus(registered)
        }
        val invoked = runCatching {
            target.requestFocus()
            true
        }.getOrDefault(false)
        return invoked && !fromNode.isFocused
    }

    /**
     * Single centralized D-Pad handler implementing Option 1 Reverse Wrap, strict row-by-row
     * vertical traversal, automatic off-screen scroll-ahead, Left Sidebar exit at (0, 0),
     * authored directional FocusRequester overrides, and GPU Elastic Bounce on true boundaries.
     */
    internal fun handleDpadKey(fromNode: TvDpadNodeEntry, key: Key): Boolean {
        if (!isActive) return false

        // Per-node custom edge override (e.g., split-pane jump or live-webpage pointer trigger)
        if (fromNode.onEdgeOverride?.invoke(key) == true) {
            return true
        }

        // Let custom horizontal controls (such as video seekbar scrubber) keep Left/Right natively
        if (!fromNode.consumeHorizontal && (key == Key.DirectionLeft || key == Key.DirectionRight)) {
            return false
        }

        // Honor authored directional focus links (up/down/left/right) before dynamic geometry
        val explicitTarget = when (key) {
            Key.DirectionUp -> fromNode.explicitDirections?.up
            Key.DirectionDown -> fromNode.explicitDirections?.down
            Key.DirectionLeft -> fromNode.explicitDirections?.left
            Key.DirectionRight -> fromNode.explicitDirections?.right
            else -> null
        }
        if (explicitTarget === FocusRequester.Cancel) {
            val dir = when (key) {
                Key.DirectionUp -> TvDpadDirection.UP
                Key.DirectionDown -> TvDpadDirection.DOWN
                Key.DirectionLeft -> TvDpadDirection.LEFT
                Key.DirectionRight -> TvDpadDirection.RIGHT
                else -> null
            }
            if (dir != null) fromNode.onElasticBump?.invoke(dir)
            return true
        }
        if (explicitTarget != null && explicitTarget !== FocusRequester.Default) {
            if (requestExplicitTargetFocus(fromNode, explicitTarget)) {
                return true
            }
        }

        val rows = computeDynamicRows()
        if (rows.isEmpty()) return false
        val pos = locateNode(rows, fromNode.id) ?: run {
            restoreLastOrFirstFocus()
            return true
        }
        val (rIdx, cIdx) = pos
        val currentRow = rows[rIdx]

        return when (key) {
            Key.DirectionRight -> {
                if (cIdx + 1 < currentRow.size) {
                    requestNodeFocus(currentRow[cIdx + 1])
                } else {
                    // Check if current horizontal LazyRow has more off-screen items to the right
                    val hContainer = findEnclosingContainer(fromNode, isVertical = false)
                    if (hContainer != null && hContainer.canScrollForward()) {
                        scrollHorizontalAndFocus(
                            fromNode = fromNode,
                            container = hContainer,
                            forward = true,
                            onFallback = {
                                if (wrapRightToNextRow) {
                                    wrapRightToNextRowOrBounce(fromNode, rIdx)
                                } else if (onEdgeOverflow?.invoke(TvDpadDirection.RIGHT) != true) {
                                    fromNode.onElasticBump?.invoke(TvDpadDirection.RIGHT)
                                }
                            }
                        )
                    } else if (wrapRightToNextRow) {
                        wrapRightToNextRowOrBounce(fromNode, rIdx)
                    } else if (onEdgeOverflow?.invoke(TvDpadDirection.RIGHT) != true) {
                        fromNode.onElasticBump?.invoke(TvDpadDirection.RIGHT)
                    }
                }
                true
            }

            Key.DirectionLeft -> {
                if (cIdx - 1 >= 0) {
                    requestNodeFocus(currentRow[cIdx - 1])
                } else {
                    // Check if current horizontal LazyRow has more off-screen items to the left
                    val hContainer = findEnclosingContainer(fromNode, isVertical = false)
                    if (hContainer != null && hContainer.canScrollBackward()) {
                        scrollHorizontalAndFocus(
                            fromNode = fromNode,
                            container = hContainer,
                            forward = false,
                            onFallback = {
                                wrapLeftToPrevRowOrExit(fromNode, rIdx)
                            }
                        )
                    } else {
                        wrapLeftToPrevRowOrExit(fromNode, rIdx)
                    }
                }
                true
            }

            Key.DirectionDown -> {
                val enclosingVertical = findEnclosingContainer(fromNode, isVertical = true)
                val nextRow = rows.getOrNull(rIdx + 1)
                val nextInsideSameContainer = nextRow != null &&
                    (enclosingVertical == null || nextRow.any { it.verticalScrollContainer === enclosingVertical })

                if (nextRow != null && nextInsideSameContainer) {
                    if (!requestRowFocus(nextRow, preferredFrom = fromNode)) {
                        for (lookAhead in (rIdx + 2) until rows.size) {
                            if (requestRowFocus(rows[lookAhead], preferredFrom = fromNode)) break
                        }
                    }
                } else if (enclosingVertical != null && enclosingVertical.canScrollForward()) {
                    scrollVerticalAndFocus(
                        fromNode = fromNode,
                        container = enclosingVertical,
                        forward = true,
                        pickFirstCol = false,
                        pickLastCol = false,
                        onEdgeReached = {
                            val postRows = computeDynamicRows()
                            val postIdx = locateNode(postRows, fromNode.id)?.first
                            val fallbackNext = if (postIdx != null) postRows.getOrNull(postIdx + 1) else null
                            if (fallbackNext != null && requestRowFocus(fallbackNext, preferredFrom = fromNode)) {
                                return@scrollVerticalAndFocus
                            }
                            if (onEdgeOverflow?.invoke(TvDpadDirection.DOWN) != true) {
                                fromNode.onElasticBump?.invoke(TvDpadDirection.DOWN)
                            }
                        }
                    )
                } else if (nextRow != null) {
                    requestRowFocus(nextRow, preferredFrom = fromNode)
                } else {
                    val vContainer = findVerticalContainerForDirection(fromNode, forward = true)
                    if (vContainer != null) {
                        scrollVerticalAndFocus(
                            fromNode = fromNode,
                            container = vContainer,
                            forward = true,
                            pickFirstCol = false,
                            pickLastCol = false,
                            onEdgeReached = {
                                if (onEdgeOverflow?.invoke(TvDpadDirection.DOWN) != true) {
                                    fromNode.onElasticBump?.invoke(TvDpadDirection.DOWN)
                                }
                            }
                        )
                    } else if (onEdgeOverflow?.invoke(TvDpadDirection.DOWN) != true) {
                        fromNode.onElasticBump?.invoke(TvDpadDirection.DOWN)
                    }
                }
                true
            }

            Key.DirectionUp -> {
                val enclosingVertical = findEnclosingContainer(fromNode, isVertical = true)
                val prevRow = if (rIdx - 1 >= 0) rows[rIdx - 1] else null
                val prevInsideSameContainer = prevRow != null &&
                    (enclosingVertical == null || prevRow.any { it.verticalScrollContainer === enclosingVertical })

                if (prevRow != null && prevInsideSameContainer) {
                    if (!requestRowFocus(prevRow, preferredFrom = fromNode)) {
                        for (lookBack in (rIdx - 2) downTo 0) {
                            if (requestRowFocus(rows[lookBack], preferredFrom = fromNode)) break
                        }
                    }
                } else if (enclosingVertical != null && enclosingVertical.canScrollBackward()) {
                    scrollVerticalAndFocus(
                        fromNode = fromNode,
                        container = enclosingVertical,
                        forward = false,
                        pickFirstCol = false,
                        pickLastCol = false,
                        onEdgeReached = {
                            val postRows = computeDynamicRows()
                            val postIdx = locateNode(postRows, fromNode.id)?.first
                            val fallbackPrev = if (postIdx != null && postIdx - 1 >= 0) postRows[postIdx - 1] else null
                            if (fallbackPrev != null && requestRowFocus(fallbackPrev, preferredFrom = fromNode)) {
                                return@scrollVerticalAndFocus
                            }
                            if (onEdgeOverflow?.invoke(TvDpadDirection.UP) != true) {
                                fromNode.onElasticBump?.invoke(TvDpadDirection.UP)
                            }
                        }
                    )
                } else if (prevRow != null) {
                    requestRowFocus(prevRow, preferredFrom = fromNode)
                } else {
                    val vContainer = findVerticalContainerForDirection(fromNode, forward = false)
                    if (vContainer != null) {
                        scrollVerticalAndFocus(
                            fromNode = fromNode,
                            container = vContainer,
                            forward = false,
                            pickFirstCol = false,
                            pickLastCol = false,
                            onEdgeReached = {
                                if (onEdgeOverflow?.invoke(TvDpadDirection.UP) != true) {
                                    fromNode.onElasticBump?.invoke(TvDpadDirection.UP)
                                }
                            }
                        )
                    } else if (onEdgeOverflow?.invoke(TvDpadDirection.UP) != true) {
                        fromNode.onElasticBump?.invoke(TvDpadDirection.UP)
                    }
                }
                true
            }

            else -> false
        }
    }

    private fun wrapRightToNextRowOrBounce(fromNode: TvDpadNodeEntry, currentRowIdx: Int) {
        val rows = computeDynamicRows()
        val liveIdx = locateNode(rows, fromNode.id)?.first ?: currentRowIdx
        val enclosingVertical = findEnclosingContainer(fromNode, isVertical = true)
        val nextRow = rows.getOrNull(liveIdx + 1)
        val nextInsideSameContainer = nextRow != null &&
            (enclosingVertical == null || nextRow.any { it.verticalScrollContainer === enclosingVertical })

        if (nextRow != null && nextInsideSameContainer) {
            if (requestRowFocus(nextRow)) return
        }
        val vContainer = findVerticalContainerForDirection(fromNode, forward = true)
        if (vContainer != null) {
            scrollVerticalAndFocus(
                fromNode = fromNode,
                container = vContainer,
                forward = true,
                pickFirstCol = true,
                pickLastCol = false,
                onEdgeReached = {
                    val postRows = computeDynamicRows()
                    val postIdx = locateNode(postRows, fromNode.id)?.first
                    val fallbackNext = if (postIdx != null) postRows.getOrNull(postIdx + 1) else null
                    if (fallbackNext != null && requestRowFocus(fallbackNext)) {
                        return@scrollVerticalAndFocus
                    }
                    if (onEdgeOverflow?.invoke(TvDpadDirection.RIGHT) != true) {
                        fromNode.onElasticBump?.invoke(TvDpadDirection.RIGHT)
                    }
                }
            )
        } else if (nextRow != null && requestRowFocus(nextRow)) {
            return
        } else if (onEdgeOverflow?.invoke(TvDpadDirection.RIGHT) != true) {
            fromNode.onElasticBump?.invoke(TvDpadDirection.RIGHT)
        }
    }

    private fun wrapLeftToPrevRowOrExit(fromNode: TvDpadNodeEntry, currentRowIdx: Int) {
        val rows = computeDynamicRows()
        val liveIdx = locateNode(rows, fromNode.id)?.first ?: currentRowIdx
        val enclosingVertical = findEnclosingContainer(fromNode, isVertical = true)
        val prevRow = if (liveIdx - 1 >= 0) rows[liveIdx - 1] else null
        val prevInsideSameContainer = prevRow != null &&
            (enclosingVertical == null || prevRow.any { it.verticalScrollContainer === enclosingVertical })

        if (prevRow != null && prevInsideSameContainer) {
            // Option 1 Reverse Wrap: jump straight to the previous row's dynamic LAST item inside same region
            if (requestRowFocus(prevRow, reverseOrder = true)) return
        }

        // If the current scroll container still has hidden items above, scroll upward FIRST before stepping out to fixed chrome
        if (enclosingVertical != null && enclosingVertical.canScrollBackward()) {
            scrollVerticalAndFocus(
                fromNode = fromNode,
                container = enclosingVertical,
                forward = false,
                pickFirstCol = false,
                pickLastCol = true,
                onEdgeReached = {
                    val postRows = computeDynamicRows()
                    val postIdx = locateNode(postRows, fromNode.id)?.first
                    val headerRow = if (postIdx != null && postIdx - 1 >= 0) postRows[postIdx - 1] else null
                    if (headerRow != null && requestRowFocus(headerRow, reverseOrder = true)) {
                        return@scrollVerticalAndFocus
                    }
                    handleTopLeftOriginExit(fromNode)
                }
            )
            return
        }

        // No more hidden items inside enclosing container: step upward to any fixed row above (e.g., Toolbar / Tabs)
        if (prevRow != null) {
            for (lookBack in (liveIdx - 1) downTo 0) {
                if (requestRowFocus(rows[lookBack], reverseOrder = true)) return
            }
        }

        // Otherwise check if an unentered vertical container exists above
        val vContainerAbove = findVerticalContainerForDirection(fromNode, forward = false)
        if (vContainerAbove != null) {
            scrollVerticalAndFocus(
                fromNode = fromNode,
                container = vContainerAbove,
                forward = false,
                pickFirstCol = false,
                pickLastCol = true,
                onEdgeReached = {
                    handleTopLeftOriginExit(fromNode)
                }
            )
        } else {
            handleTopLeftOriginExit(fromNode)
        }
    }

    private fun handleTopLeftOriginExit(fromNode: TvDpadNodeEntry) {
        if (onEdgeOverflow?.invoke(TvDpadDirection.LEFT) == true) return
        if (exitLeftToSidebar && onExitLeft != null) {
            onExitLeft?.invoke()
        } else {
            fromNode.onElasticBump?.invoke(TvDpadDirection.LEFT)
        }
    }

    /**
     * Vertical target column selection:
     * Picks the item in [targetRow] whose horizontal center is closest to [fromNode].
     * Naturally keeps column alignment across grids while ALWAYS landing on right-aligned
     * or single-item rows without ever skipping them.
     */
    private fun pickVerticalTarget(
        fromNode: TvDpadNodeEntry,
        targetRow: List<TvDpadNodeEntry>
    ): TvDpadNodeEntry {
        if (targetRow.size == 1) return targetRow.first()
        val fromX = fromNode.bounds.center.x
        return targetRow.minByOrNull { abs(it.bounds.center.x - fromX) } ?: targetRow.first()
    }

    private fun scrollHorizontalAndFocus(
        fromNode: TvDpadNodeEntry,
        container: TvDpadScrollContainerEntry,
        forward: Boolean,
        onFallback: () -> Unit
    ) {
        pendingFocusJob?.cancel()
        pendingFocusJob = scope.launch {
            val stepPx = (fromNode.bounds.width.coerceAtLeast(140f) + 32f) * if (forward) 1f else -1f
            for (attempt in 0 until 2) {
                val canMore = if (forward) container.canScrollForward() else container.canScrollBackward()
                if (!canMore) break
                runCatching { container.scrollByPx(stepPx) }
                // Wait a single composition/layout frame so revealed off-screen bounds settle
                withFrameNanos { }
                val freshRows = computeDynamicRows()
                val freshPos = locateNode(freshRows, fromNode.id)
                if (freshPos != null) {
                    val (fr, fc) = freshPos
                    val row = freshRows[fr]
                    val candidate = if (forward) row.getOrNull(fc + 1) else row.getOrNull(fc - 1)
                    if (candidate != null && requestNodeFocus(candidate)) {
                        return@launch
                    }
                } else {
                    // Original node scrolled out of composition; land on the newly revealed edge item in container
                    val containerItems = freshRows.flatten().filter { n ->
                        n.bounds.center.x in container.bounds.left..container.bounds.right &&
                            n.bounds.center.y in container.bounds.top..container.bounds.bottom
                    }
                    val edge = if (forward) containerItems.lastOrNull() else containerItems.firstOrNull()
                    if (edge != null && requestNodeFocus(edge)) {
                        return@launch
                    }
                }
            }
            onFallback()
        }
    }

    private fun scrollVerticalAndFocus(
        fromNode: TvDpadNodeEntry,
        container: TvDpadScrollContainerEntry,
        forward: Boolean,
        pickFirstCol: Boolean,
        pickLastCol: Boolean,
        onEdgeReached: () -> Unit
    ) {
        pendingFocusJob?.cancel()
        pendingFocusJob = scope.launch {
            val baseStep = maxOf(fromNode.bounds.height + 36f, container.bounds.height * 0.34f).coerceAtLeast(120f)
            val deltaPx = if (forward) baseStep else -baseStep
            for (attempt in 0 until 8) {
                val canMore = if (forward) container.canScrollForward() else container.canScrollBackward()
                if (!canMore) break
                runCatching { container.scrollByPx(deltaPx) }
                // Yield one frame so LazyColumn/LazyGrid updates node bounds immediately
                withFrameNanos { }
                val freshRows = computeDynamicRows()
                if (freshRows.isEmpty()) continue
                val freshPos = locateNode(freshRows, fromNode.id)
                val targetRow: List<TvDpadNodeEntry>? = if (freshPos != null) {
                    val fr = freshPos.first
                    val candidateRow = if (forward) freshRows.getOrNull(fr + 1) else freshRows.getOrNull(fr - 1)
                    // Prefer rows inside this same container while scrolling inside it
                    candidateRow?.takeIf { row -> row.any { it.verticalScrollContainer === container } }
                } else {
                    val insideContainerRows = freshRows.filter { row -> row.any { it.verticalScrollContainer === container } }
                    if (forward) insideContainerRows.lastOrNull() else insideContainerRows.firstOrNull()
                }
                if (targetRow != null && targetRow.isNotEmpty()) {
                    val target = when {
                        pickFirstCol -> targetRow.first()
                        pickLastCol -> targetRow.last()
                        else -> pickVerticalTarget(fromNode, targetRow)
                    }
                    if (requestNodeFocus(target)) {
                        return@launch
                    }
                }
            }
            onEdgeReached()
        }
    }

    // Resolves the best direct focus target node inside this layer (remembered or first dynamic item).
    private fun resolveSelfTarget(preferRemembered: Boolean): TvDpadNodeEntry? {
        if (preferRemembered) {
            val remembered = lastFocusedNodeId?.let { nodes[it] }
                ?.takeIf { it.isEnabled && it.isVisible && it.bounds.height >= 4f && it.bounds.width >= 4f }
            if (remembered != null) return remembered
        }
        return computeDynamicRows()
            .firstOrNull()
            ?.firstOrNull { it.bounds.height >= 4f && it.bounds.width >= 4f }
    }

    // Builds an ordered list of enabled linked sub-layers favoring preferred initial or last active pane.
    private fun orderedSubLayers(preferLastActive: Boolean): List<TvDpadLayer> {
        if (linkedLayers.isEmpty()) return emptyList()
        val ordered = LinkedHashSet<TvDpadLayer>()
        if (preferLastActive) {
            lastActiveSubLayer?.takeIf { it in linkedLayers && it.hostEnabled }?.let { ordered.add(it) }
            preferredInitialLayer?.takeIf { it in linkedLayers && it.hostEnabled }?.let { ordered.add(it) }
        } else {
            preferredInitialLayer?.takeIf { it in linkedLayers && it.hostEnabled }?.let { ordered.add(it) }
            lastActiveSubLayer?.takeIf { it in linkedLayers && it.hostEnabled }?.let { ordered.add(it) }
        }
        linkedLayers.filterTo(ordered) { it.hostEnabled }
        return ordered.toList()
    }

    /**
     * Focuses dynamic (0, 0) — the top-leftmost visible control in this layer (or preferred linked
     * sub-pane for multi-pane containers) — with frame-aligned retries for newly opened modals.
     */
    fun focusFirstItem(onFocused: (() -> Unit)? = null) {
        pendingFocusJob?.cancel()
        pendingFocusJob = scope.launch {
            // Retry across animation settle frames so popups and overlays deterministically claim focus.
            val retryDelays = longArrayOf(0L, 28L, 64L, 120L, 200L, 300L)
            for (waitMs in retryDelays) {
                if (waitMs == 0L) withFrameNanos { } else delay(waitMs)
                if (!isActive) return@launch
                if (hasFocusedNode()) {
                    onFocused?.invoke()
                    return@launch
                }
                val firstSelf = resolveSelfTarget(preferRemembered = false)
                if (firstSelf != null && requestNodeFocus(firstSelf)) {
                    onFocused?.invoke()
                    return@launch
                }
                // Delegate cleanly to linked sub-panes when this layer acts as a multi-pane root container.
                for (sub in orderedSubLayers(preferLastActive = false)) {
                    val subTarget = sub.resolveSelfTarget(preferRemembered = false)
                        ?: sub.orderedSubLayers(preferLastActive = false).firstNotNullOfOrNull { it.resolveSelfTarget(false) }
                    if (subTarget != null && requestNodeFocus(subTarget)) {
                        onFocused?.invoke()
                        return@launch
                    }
                }
            }
        }
    }

    /**
     * Restores focus to the last focused control in this layer (or the exact linked sub-pane where
     * the user left off) if still mounted, otherwise falls back cleanly to the first available item.
     */
    fun restoreLastOrFirstFocus(forceSelfFocus: Boolean = false) {
        pendingFocusJob?.cancel()
        if (forceSelfFocus) {
            val immediateTarget = resolveSelfTarget(preferRemembered = true)
            if (immediateTarget != null && requestNodeFocus(immediateTarget)) {
                return
            }
        }
        pendingFocusJob = scope.launch {
            // Wait a frame after overlay unmount before restoring focus to underlying items.
            val retryDelays = longArrayOf(0L, 28L, 72L, 140L, 220L)
            for (waitMs in retryDelays) {
                if (waitMs == 0L) withFrameNanos { } else delay(waitMs)
                if (!isActive) return@launch
                val alreadyFocused = if (forceSelfFocus) {
                    nodes.values.any { it.isFocused }
                } else {
                    hasFocusedNode()
                }
                if (alreadyFocused) return@launch

                if (!forceSelfFocus && !lastFocusedWasSelf) {
                    val sub = lastActiveSubLayer?.takeIf { it in linkedLayers && it.hostEnabled }
                    val subTarget = sub?.resolveSelfTarget(preferRemembered = true)
                    if (subTarget != null && requestNodeFocus(subTarget)) {
                        return@launch
                    }
                }

                val target = resolveSelfTarget(preferRemembered = true)
                if (target != null && requestNodeFocus(target)) {
                    return@launch
                }

                if (!forceSelfFocus) {
                    for (sub in orderedSubLayers(preferLastActive = true)) {
                        val subTarget = sub.resolveSelfTarget(preferRemembered = true)
                            ?: sub.orderedSubLayers(preferLastActive = true).firstNotNullOfOrNull { it.resolveSelfTarget(true) }
                        if (subTarget != null && requestNodeFocus(subTarget)) {
                            return@launch
                        }
                    }
                }
            }
        }
    }

    /** Returns true if any mounted node inside this layer or linked pane sublayer currently holds focus. */
    fun hasFocusedNode(): Boolean =
        nodes.values.any { it.isFocused } || linkedLayers.any { it.hasFocusedNode() }

    /** Returns count of currently mounted interactive nodes tracked in this layer. */
    internal fun nodeCount(): Int = nodes.size + linkedLayers.sumOf { it.nodeCount() }
}

/** Remember a screen/pane-scoped [TvDpadLayer] bound to the current display density. */
@Composable
fun rememberTvDpadLayer(layerId: String): TvDpadLayer {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val metrics = LocalNexusMetrics.current
    val tolerancePx = with(density) { metrics.gapMd.toPx() }
    return remember(layerId, scope, tolerancePx) {
        TvDpadLayer(layerId = layerId, scope = scope, rowTolerancePx = tolerancePx)
    }
}

/**
 * Isolates a subtree (such as the Left Main Sidebar) from outer [TvDpadLayer] capture so its
 * controls keep their own native rail behavior without registering into workspace layers.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadIsolate(): Modifier = this.modifierLocalProvider(ModifierLocalTvDpadLayer) { null }

/**
 * Root workspace screen layer modifier.
 * - Provides a dynamic [TvDpadLayer] to all descendant interactive controls via ModifierLocal.
 * - Listens to [LocalWorkspaceEntryNonce] so pressing Right (▶) or OK on any Left Sidebar tab
 *   opens the screen and focuses dynamic (0, 0) immediately.
 * - Registers with [LocalTvDpadDirector] so closing any popup automatically restores focus here.
 * - Exits cleanly to the Left Sidebar when pressing Left (◀) at true (0, 0).
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadWorkspaceLayer(
    layerId: String,
    isScreenActive: Boolean = true,
    entryEnabled: Boolean = true,
    exitLeftToSidebar: Boolean = true,
    wrapRightToNextRow: Boolean = true,
    externalLayer: TvDpadLayer? = null,
    onExitLeft: (() -> Unit)? = null,
    onEdgeOverflow: ((TvDpadDirection) -> Boolean)? = null,
    onEnterOverride: (() -> Boolean)? = null
): Modifier = composed {
    val layer = externalLayer ?: rememberTvDpadLayer(layerId)
    val director = LocalTvDpadDirector.current
    val returnToSidebar = LocalReturnToSidebar.current
    val entryNonce = LocalWorkspaceEntryNonce.current
    val latestOnExitLeft by rememberUpdatedState(onExitLeft ?: returnToSidebar)
    val latestOnEdgeOverflow by rememberUpdatedState(onEdgeOverflow)
    val latestOnEnterOverride by rememberUpdatedState(onEnterOverride)
    var lastHandledNonce by remember(layerId) { mutableIntStateOf(0) }

    // Automatically pause workspace routing whenever a modal or popover sits above it.
    layer.hostEnabled = isScreenActive
    layer.setEffectiveActive(director?.hasOpenModal() != true)
    layer.exitLeftToSidebar = exitLeftToSidebar
    layer.wrapRightToNextRow = wrapRightToNextRow
    layer.onExitLeft = { latestOnExitLeft() }
    layer.onEdgeOverflow = { dir -> latestOnEdgeOverflow?.invoke(dir) ?: false }

    DisposableEffect(director, layer, isScreenActive) {
        if (isScreenActive) {
            director?.setActiveWorkspace(layer)
        }
        onDispose {
            director?.clearActiveWorkspace(layer)
        }
    }

    LaunchedEffect(isScreenActive, entryNonce, entryEnabled) {
        if (!isScreenActive || !entryEnabled) return@LaunchedEffect
        if (entryNonce > 0 && entryNonce != lastHandledNonce) {
            lastHandledNonce = entryNonce
            if (latestOnEnterOverride?.invoke() != true) {
                layer.focusFirstItem()
            }
        }
    }

    this.modifierLocalProvider(ModifierLocalTvDpadLayer) { layer }
}

/**
 * Split-pane / sub-panel layer modifier (e.g., Settings right detail pane or Live TV preview pane).
 * Creates an independent dynamic row grid for this pane with custom edge handoffs between panes.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadPaneLayer(
    layer: TvDpadLayer,
    isActive: Boolean = true,
    exitLeftToSidebar: Boolean = false,
    wrapRightToNextRow: Boolean = true,
    ignoreModalPause: Boolean = false,
    parentModalLayer: TvDpadLayer? = null,
    onExitLeft: (() -> Unit)? = null,
    onEdgeOverflow: ((TvDpadDirection) -> Boolean)? = null
): Modifier = composed {
    val director = LocalTvDpadDirector.current
    val returnToSidebar = LocalReturnToSidebar.current
    val latestOnExitLeft by rememberUpdatedState(onExitLeft ?: returnToSidebar)
    val latestOnEdgeOverflow by rememberUpdatedState(onEdgeOverflow)

    // Obey the owning modal layer when nested popups open on top so covered sub-panes pause immediately.
    val allowedByDirector = when {
        director == null -> true
        parentModalLayer != null -> director.isTopOrDescendantOfTopModal(parentModalLayer)
        ignoreModalPause -> true
        else -> !director.hasOpenModal()
    }
    layer.hostEnabled = isActive
    layer.setEffectiveActive(allowedByDirector)
    layer.exitLeftToSidebar = exitLeftToSidebar
    layer.wrapRightToNextRow = wrapRightToNextRow
    layer.onExitLeft = { latestOnExitLeft() }
    layer.onEdgeOverflow = { dir -> latestOnEdgeOverflow?.invoke(dir) ?: false }

    this.modifierLocalProvider(ModifierLocalTvDpadLayer) { layer }
}

/**
 * Automatic Modal / Dialog / Drawer / Overlay D-Pad Layer.
 * Attached automatically inside [tvFocusTrap] and [tvModalSurface]:
 * - Pushes a fresh dynamic [TvDpadLayer] onto [LocalTvDpadDirector] while mounted.
 * - Auto-focuses (0, 0) on first layout frame if nothing inside the modal already took focus.
 * - Pops and restores focus to the exact previously focused item underneath on dispose!
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadModalLayer(
    enabled: Boolean = true,
    autoFocusFirst: Boolean = true,
    externalLayer: TvDpadLayer? = null
): Modifier = composed {
    if (!enabled) return@composed this

    val modalId = remember { "modal_${globalDpadNodeIdGen.getAndIncrement()}" }
    val layer = externalLayer ?: rememberTvDpadLayer(modalId)
    val director = LocalTvDpadDirector.current

    // Only the topmost modal (and its linked sub-panes) stays active while nested modals are stacked.
    layer.hostEnabled = true
    layer.setEffectiveActive(director == null || director.isTopModal(layer))
    layer.exitLeftToSidebar = false
    if (externalLayer == null) {
        layer.onExitLeft = null
        layer.onEdgeOverflow = null
    }

    DisposableEffect(director, layer) {
        director?.pushModalLayer(layer)
        onDispose {
            director?.popModalLayer(layer, restoreUnderlyingFocus = true)
        }
    }

    LaunchedEffect(layer, autoFocusFirst) {
        if (!autoFocusFirst) return@LaunchedEffect
        // Yield briefly so explicit TvModalFocusAnchor targets claim priority if mounted, then fall back to item (0,0).
        withFrameNanos { }
        delay(36L)
        if (!layer.isActive) return@LaunchedEffect
        if (!layer.hasFocusedNode()) {
            layer.focusFirstItem()
        }
    }

    this.modifierLocalProvider(ModifierLocalTvDpadLayer) { layer }
}

/**
 * Declares explicit authored D-Pad directional targets (up / down / left / right) that are
 * honored FIRST by [TvDpadLayer.handleDpadKey] and mirrored into Compose's native [focusProperties].
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvFocusDirections(
    up: FocusRequester? = null,
    down: FocusRequester? = null,
    left: FocusRequester? = null,
    right: FocusRequester? = null
): Modifier = composed {
    val holder = remember { TvDpadExplicitDirections() }
    holder.up = up
    holder.down = down
    holder.left = left
    holder.right = right
    this
        .modifierLocalProvider(ModifierLocalTvDpadDirections) { holder }
        .focusProperties {
            if (up != null) this.up = up
            if (down != null) this.down = down
            if (left != null) this.left = left
            if (right != null) this.right = right
        }
}

/**
 * Automatically wired inside [Modifier.tvInteractive] — attaches every button, card, tab, chip,
 * and text input in the entire app to the active [TvDpadLayer] with ZERO per-screen hardcoding
 * and built-in GPU Elastic Bounce feedback.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadAutoNode(
    enabled: Boolean = true,
    consumeHorizontal: Boolean = true,
    externalRequester: FocusRequester? = null,
    onEdgeOverride: ((Key) -> Boolean)? = null
): Modifier = composed {
    val ambientInputRequester = LocalTvInputDisplayRequester.current
    val ownRequester = remember { FocusRequester() }
    val activeRequester = externalRequester ?: ambientInputRequester ?: ownRequester
    val needsAttachRequester = externalRequester == null && ambientInputRequester == null

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val metrics = LocalNexusMetrics.current
    val bouncePx = with(density) { metrics.gapSm.toPx() }
    val bumpOffsetX = remember { Animatable(0f) }
    val bumpOffsetY = remember { Animatable(0f) }
    var bumpJob by remember { mutableStateOf<Job?>(null) }

    var currentLayer by remember { mutableStateOf<TvDpadLayer?>(null) }
    val nodeEntry = remember(activeRequester) {
        TvDpadNodeEntry(requester = activeRequester)
    }

    val latestOverride by rememberUpdatedState(onEdgeOverride)
    nodeEntry.isEnabled = enabled
    nodeEntry.consumeHorizontal = consumeHorizontal
    nodeEntry.onEdgeOverride = latestOverride
    nodeEntry.onElasticBump = { dir ->
        bumpJob?.cancel()
        bumpJob = scope.launch {
            when (dir) {
                TvDpadDirection.RIGHT -> {
                    bumpOffsetX.animateTo(bouncePx, tween(58))
                    bumpOffsetX.animateTo(0f, spring(dampingRatio = 0.44f, stiffness = 780f))
                }
                TvDpadDirection.LEFT -> {
                    bumpOffsetX.animateTo(-bouncePx, tween(58))
                    bumpOffsetX.animateTo(0f, spring(dampingRatio = 0.44f, stiffness = 780f))
                }
                TvDpadDirection.DOWN -> {
                    bumpOffsetY.animateTo(bouncePx, tween(58))
                    bumpOffsetY.animateTo(0f, spring(dampingRatio = 0.44f, stiffness = 780f))
                }
                TvDpadDirection.UP -> {
                    bumpOffsetY.animateTo(-bouncePx, tween(58))
                    bumpOffsetY.animateTo(0f, spring(dampingRatio = 0.44f, stiffness = 780f))
                }
            }
        }
    }

    DisposableEffect(currentLayer, nodeEntry) {
        val registered = currentLayer
        registered?.registerNode(nodeEntry)
        // Flush any focus state reported on frame 0 before modifierLocalConsumer attached this layer.
        if (nodeEntry.isFocused) {
            registered?.onNodeFocusChanged(nodeEntry, true)
        }
        onDispose {
            bumpJob?.cancel()
            registered?.unregisterNode(nodeEntry)
        }
    }

    var lastRepeatDispatchMs by remember { mutableLongStateOf(0L) }

    this
        .modifierLocalConsumer {
            currentLayer = ModifierLocalTvDpadLayer.current
            nodeEntry.verticalScrollContainer = ModifierLocalTvDpadVerticalScroll.current
            nodeEntry.horizontalScrollContainer = ModifierLocalTvDpadHorizontalScroll.current
            nodeEntry.explicitDirections = ModifierLocalTvDpadDirections.current
        }
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                val b = coords.boundsInRoot()
                nodeEntry.bounds = b
                nodeEntry.isVisible = b.width > 1f && b.height > 1f && b.right > -400f && b.bottom > -400f
            } else {
                nodeEntry.isVisible = false
            }
        }
        .graphicsLayer {
            translationX = bumpOffsetX.value
            translationY = bumpOffsetY.value
        }
        .then(if (needsAttachRequester) Modifier.focusRequester(activeRequester) else Modifier)
        .onFocusChanged { state ->
            // Persist focus locally first so frame-0 focus inside newly opened Dialogs is never dropped.
            nodeEntry.isFocused = state.isFocused
            currentLayer?.onNodeFocusChanged(nodeEntry, state.isFocused)
        }
        .onPreviewKeyEvent { event ->
            val layer = currentLayer ?: return@onPreviewKeyEvent false
            if (!enabled || !layer.isActive) return@onPreviewKeyEvent false
            val isArrow = event.key == Key.DirectionRight ||
                event.key == Key.DirectionLeft ||
                event.key == Key.DirectionDown ||
                event.key == Key.DirectionUp
            if (!isArrow) return@onPreviewKeyEvent false
            if (!consumeHorizontal && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)) {
                return@onPreviewKeyEvent false
            }
            // Swallow KeyUp so directional events never leak to underlying Compose spatial search
            if (event.type == KeyEventType.KeyUp) return@onPreviewKeyEvent true
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val nowMs = SystemClock.uptimeMillis()
            if (shouldThrottleRepeatDpadKey(event.nativeKeyEvent.repeatCount, nowMs, lastRepeatDispatchMs)) {
                return@onPreviewKeyEvent true
            }
            lastRepeatDispatchMs = nowMs
            layer.handleDpadKey(nodeEntry, event.key)
        }
}

/**
 * Registers a [LazyListState] (LazyColumn or LazyRow) for automatic off-screen scroll-ahead
 * inside the active [TvDpadLayer]. Zero hardcoded row counts required!
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadScrollContainer(
    state: LazyListState,
    isVertical: Boolean
): Modifier = composed {
    var currentLayer by remember { mutableStateOf<TvDpadLayer?>(null) }
    val entry = remember(state, isVertical) {
        TvDpadScrollContainerEntry(
            isVertical = isVertical,
            canScrollForward = { state.canScrollForward },
            canScrollBackward = { state.canScrollBackward },
            scrollByPx = { delta ->
                // 56ms smooth scroll-ahead finishes cleanly inside the 64ms repeat gate without canceling in-flight motion
                state.animateScrollBy(delta, tween(durationMillis = 56, easing = FastOutSlowInEasing))
            }
        )
    }

    DisposableEffect(currentLayer, entry) {
        val registered = currentLayer
        registered?.registerScrollContainer(entry)
        onDispose {
            registered?.unregisterScrollContainer(entry)
        }
    }

    val localScrollKey = if (isVertical) ModifierLocalTvDpadVerticalScroll else ModifierLocalTvDpadHorizontalScroll
    this
        .modifierLocalConsumer { currentLayer = ModifierLocalTvDpadLayer.current }
        .modifierLocalProvider(localScrollKey) { entry }
        .onGloballyPositioned { coords ->
            entry.bounds = if (coords.isAttached) coords.boundsInRoot() else Rect.Zero
        }
}

/**
 * Registers a [LazyGridState] (LazyVerticalGrid) for automatic off-screen scroll-ahead
 * inside the active [TvDpadLayer]. Zero hardcoded row counts required!
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadScrollContainer(
    state: LazyGridState,
    isVertical: Boolean = true
): Modifier = composed {
    var currentLayer by remember { mutableStateOf<TvDpadLayer?>(null) }
    val entry = remember(state, isVertical) {
        TvDpadScrollContainerEntry(
            isVertical = isVertical,
            canScrollForward = { state.canScrollForward },
            canScrollBackward = { state.canScrollBackward },
            scrollByPx = { delta ->
                // 56ms smooth scroll-ahead finishes cleanly inside the 64ms repeat gate without canceling in-flight motion
                state.animateScrollBy(delta, tween(durationMillis = 56, easing = FastOutSlowInEasing))
            }
        )
    }

    DisposableEffect(currentLayer, entry) {
        val registered = currentLayer
        registered?.registerScrollContainer(entry)
        onDispose {
            registered?.unregisterScrollContainer(entry)
        }
    }

    val localScrollKey = if (isVertical) ModifierLocalTvDpadVerticalScroll else ModifierLocalTvDpadHorizontalScroll
    this
        .modifierLocalConsumer { currentLayer = ModifierLocalTvDpadLayer.current }
        .modifierLocalProvider(localScrollKey) { entry }
        .onGloballyPositioned { coords ->
            entry.bounds = if (coords.isAttached) coords.boundsInRoot() else Rect.Zero
        }
}

/**
 * Registers a Compose [ScrollState] (`verticalScroll` or `horizontalScroll`) for automatic
 * off-screen scroll-ahead inside the active [TvDpadLayer].
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvDpadScrollContainer(
    state: ScrollState,
    isVertical: Boolean = true
): Modifier = composed {
    var currentLayer by remember { mutableStateOf<TvDpadLayer?>(null) }
    val entry = remember(state, isVertical) {
        TvDpadScrollContainerEntry(
            isVertical = isVertical,
            canScrollForward = { state.canScrollForward },
            canScrollBackward = { state.canScrollBackward },
            scrollByPx = { delta ->
                // 56ms smooth scroll-ahead finishes cleanly inside the 64ms repeat gate without canceling in-flight motion
                state.animateScrollBy(delta, tween(durationMillis = 56, easing = FastOutSlowInEasing))
            }
        )
    }

    DisposableEffect(currentLayer, entry) {
        val registered = currentLayer
        registered?.registerScrollContainer(entry)
        onDispose {
            registered?.unregisterScrollContainer(entry)
        }
    }

    val localScrollKey = if (isVertical) ModifierLocalTvDpadVerticalScroll else ModifierLocalTvDpadHorizontalScroll
    this
        .modifierLocalConsumer { currentLayer = ModifierLocalTvDpadLayer.current }
        .modifierLocalProvider(localScrollKey) { entry }
        .onGloballyPositioned { coords ->
            entry.bounds = if (coords.isAttached) coords.boundsInRoot() else Rect.Zero
        }
}

/**
 * Workspace-level directional guard kept safe without wrapping dynamic LazyColumn/LazyRow/AndroidView
 * subtrees in Compose `focusGroup()`, preventing `IllegalStateException: ActiveParent must have a focusedChild`
 * while [NexusSidebar] enforces [TvWorkspaceFocusGate] entry protection directly.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvWorkspaceFocusLock(
    enabled: Boolean = true,
    focusGate: TvWorkspaceFocusGate? = null
): Modifier = this
