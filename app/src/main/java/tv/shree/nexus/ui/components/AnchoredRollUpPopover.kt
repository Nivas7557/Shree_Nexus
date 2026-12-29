package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * Window-relative coordinates of a trigger button (e.g., Tools / Quality / Audio / Subtitles / Enhance)
 * used to anchor a roll-up popover directly above the clicked button.
 */
data class PopoverAnchorPoint(
    val centerXInWindow: Float,
    val topYInWindow: Float
)

/**
 * Tracks the host overlay's window bounds and each trigger button's coordinates so submenus
 * roll up directly from the clicked control instead of floating disconnected on the right side.
 */
@Stable
class PopoverAnchorRegistry {
    var hostLeftInWindow by mutableFloatStateOf(0f)
        internal set
    var hostTopInWindow by mutableFloatStateOf(0f)
        internal set
    var hostWidthPx by mutableFloatStateOf(0f)
        internal set
    var hostHeightPx by mutableFloatStateOf(0f)
        internal set

    private val anchors = mutableStateMapOf<String, PopoverAnchorPoint>()

    // Record the overlay host container's window position and dimensions with jitter-free threshold
    fun updateHost(left: Float, top: Float, width: Float, height: Float) {
        if (kotlin.math.abs(hostLeftInWindow - left) > 2f) hostLeftInWindow = left
        if (kotlin.math.abs(hostTopInWindow - top) > 2f) hostTopInWindow = top
        if (kotlin.math.abs(hostWidthPx - width) > 2f) hostWidthPx = width
        if (kotlin.math.abs(hostHeightPx - height) > 2f) hostHeightPx = height
    }

    // Record a trigger button's horizontal center and top edge in window coordinates (4px deadzone avoids animation jitter)
    fun updateAnchor(key: String, centerXInWindow: Float, topYInWindow: Float) {
        val prev = anchors[key]
        if (prev == null ||
            kotlin.math.abs(prev.centerXInWindow - centerXInWindow) > 4f ||
            kotlin.math.abs(prev.topYInWindow - topYInWindow) > 4f
        ) {
            anchors[key] = PopoverAnchorPoint(centerXInWindow, topYInWindow)
        }
    }

    // Resolve a trigger button's position relative to the host overlay container
    fun resolveRelative(key: String): Pair<Float, Float>? {
        val pt = anchors[key] ?: return null
        if (hostWidthPx <= 0f || hostHeightPx <= 0f) return null
        return (pt.centerXInWindow - hostLeftInWindow) to (pt.topYInWindow - hostTopInWindow)
    }
}

// Remember a stable anchor registry scoped to a player or overlay host
@Composable
fun rememberPopoverAnchorRegistry(): PopoverAnchorRegistry = remember { PopoverAnchorRegistry() }

// Attach to the root overlay Box so all anchored roll-up popovers know the exact coordinate space
fun Modifier.popoverAnchorHost(registry: PopoverAnchorRegistry): Modifier = this.onGloballyPositioned { coords ->
    val pos = coords.positionInWindow()
    registry.updateHost(
        left = pos.x,
        top = pos.y,
        width = coords.size.width.toFloat(),
        height = coords.size.height.toFloat()
    )
}

// Attach to any bottom-bar trigger pill/button so its submenu rolls up directly above it
fun Modifier.popoverAnchorTarget(registry: PopoverAnchorRegistry, key: String): Modifier = this.onGloballyPositioned { coords ->
    val pos = coords.positionInWindow()
    val centerX = pos.x + coords.size.width * 0.5f
    registry.updateAnchor(key = key, centerXInWindow = centerX, topYInWindow = pos.y)
}

/**
 * Anchored bottom-up Roll-Up Popover container with a glowing downward pointer caret connected
 * to the clicked trigger button. Optionally supports a sleek side-by-side cascading sub-panel
 * that slides open right next to the primary popover on landscape/TV screens (falling back cleanly
 * on compact widths), eliminating dead empty screen space while keeping Back navigation intuitive.
 */
@Composable
fun BoxScope.AnchoredRollUpPopover(
    visible: Boolean,
    registry: PopoverAnchorRegistry,
    anchorKey: String,
    width: Dp,
    palette: NexusPalette,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    defaultHorizontalBias: Float = 0.5f,
    defaultBottomOffsetDp: Dp? = null,
    cornerRadius: Dp? = null,
    containerColor: Color = palette.cardSurfaceBase.copy(alpha = 0.80f),
    zIndexOrder: Float = 26f,
    secondaryVisible: Boolean = false,
    secondaryWidth: Dp? = null,
    secondaryContent: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val resolvedCornerRadius = cornerRadius ?: tokens.radiusXl
    val resolvedDefaultBottomOffsetDp = defaultBottomOffsetDp ?: metrics.pctH(0.165f, 72.dp, 118.dp)
    val resolvedSecondaryWidth = secondaryWidth ?: metrics.drawerWidthNarrow
    val density = LocalDensity.current
    val edgeMarginPx = with(density) { metrics.padH.toPx() }
    val primaryWidthPx = with(density) { width.toPx() }
    val secondaryGapDp = metrics.gapMd
    val secondaryGapPx = with(density) { secondaryGapDp.toPx() }
    val secondaryWidthPx = with(density) { resolvedSecondaryWidth.toPx() }
    val anchorGapPx = with(density) { metrics.gapSm.toPx() }
    val caretHeightDp = metrics.scaledDp(9f, 7f, 12f)
    val caretWidthDp = metrics.scaledDp(18f, 14f, 22f)
    val topSafeMarginPx = with(density) { metrics.pctH(0.09f, 40.dp, 64.dp).toPx() }

    val hostW = registry.hostWidthPx
    val hostH = registry.hostHeightPx
    val relative = registry.resolveRelative(anchorKey)

    val canShowSideBySide = secondaryContent != null &&
        secondaryVisible &&
        (hostW <= 0f || hostW >= (primaryWidthPx + secondaryWidthPx + secondaryGapPx + edgeMarginPx * 2f))

    // Compute exact horizontal X and bottom offset above the clicked trigger button
    val resolvedPrimaryWidthPx = if (hostW > 0f) {
        primaryWidthPx.coerceAtMost((hostW - edgeMarginPx * 2f).coerceAtLeast(180f))
    } else {
        primaryWidthPx
    }
    val resolvedPrimaryWidthDp = with(density) { resolvedPrimaryWidthPx.toDp() }
    val resolvedSecondaryWidthDp = with(density) {
        if (hostW > 0f) {
            secondaryWidthPx.coerceAtMost((hostW - resolvedPrimaryWidthPx - secondaryGapPx - edgeMarginPx * 2f).coerceAtLeast(210f)).toDp()
        } else {
            resolvedSecondaryWidth
        }
    }
    val totalOccupiedWidthPx = if (canShowSideBySide) {
        resolvedPrimaryWidthPx + secondaryGapPx + with(density) { resolvedSecondaryWidthDp.toPx() }
    } else {
        resolvedPrimaryWidthPx
    }

    val targetCenterX = relative?.first ?: if (hostW > 0f) hostW * defaultHorizontalBias else resolvedPrimaryWidthPx * 0.5f
    val clampedLeftPx = if (hostW > 0f) {
        (targetCenterX - resolvedPrimaryWidthPx * 0.5f)
            .coerceIn(edgeMarginPx, (hostW - totalOccupiedWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
    } else {
        edgeMarginPx
    }

    val defaultBottomPx = with(density) { resolvedDefaultBottomOffsetDp.toPx() }
    val rawBottomPx = if (relative != null && hostH > 0f) {
        (hostH - relative.second + anchorGapPx).coerceAtLeast(topSafeMarginPx)
    } else {
        defaultBottomPx
    }
    // Guarantee enough vertical room for the popover card so it never overflows top of viewport
    val maxBottomPx = if (hostH > 0f) (hostH * 0.38f).coerceAtLeast(defaultBottomPx) else defaultBottomPx
    val bottomOffsetPx = rawBottomPx.coerceAtMost(maxBottomPx)
    val maxCardHeightDp = if (hostH > 0f) {
        with(density) { (hostH - bottomOffsetPx - topSafeMarginPx - caretHeightDp.toPx()).coerceAtLeast(170f).toDp() }
    } else {
        metrics.dialogMaxHeight * 0.7f
    }

    // Position the downward pointer triangle directly above the clicked button's horizontal center
    val caretInsetPx = with(density) { metrics.scaledDp(22f, 16f, 28f).toPx() }
    val caretCenterInCardPx = (targetCenterX - clampedLeftPx)
        .coerceIn(caretInsetPx, (resolvedPrimaryWidthPx - caretInsetPx).coerceAtLeast(caretInsetPx))

    // Use slideInVertically + fadeIn instead of expandVertically so child D-Pad bounds are full-height on frame 0.
    AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.slideInVertically(
            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
            initialOffsetY = { (it / 5).coerceAtLeast(24) }
        ) + fadeIn(tween(durationMillis = 200, easing = FastOutSlowInEasing)),
        exit = androidx.compose.animation.slideOutVertically(
            animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
            targetOffsetY = { (it / 6).coerceAtLeast(18) }
        ) + fadeOut(tween(durationMillis = 160, easing = FastOutSlowInEasing)),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .offset {
                IntOffset(
                    x = clampedLeftPx.roundToInt(),
                    y = -bottomOffsetPx.roundToInt()
                )
            }
            .zIndex(zIndexOrder)
            .then(modifier)
    ) {
        val popoverPrimaryLayer = rememberTvDpadLayer("popover_primary_$anchorKey")
        val popoverSecondaryLayer = rememberTvDpadLayer("popover_secondary_$anchorKey")
        val sideBySideActive = secondaryContent != null && canShowSideBySide
        popoverPrimaryLayer.wrapRightToNextRow = !sideBySideActive
        popoverPrimaryLayer.onEdgeOverflow = if (sideBySideActive) {
            { dir ->
                if (dir == TvDpadDirection.RIGHT) {
                    popoverSecondaryLayer.focusFirstItem()
                    true
                } else {
                    false
                }
            }
        } else {
            null
        }
        androidx.compose.runtime.DisposableEffect(popoverPrimaryLayer, popoverSecondaryLayer, sideBySideActive) {
            if (sideBySideActive) {
                popoverPrimaryLayer.linkSubLayer(popoverSecondaryLayer)
            } else {
                popoverPrimaryLayer.unlinkSubLayer(popoverSecondaryLayer)
            }
            onDispose {
                popoverPrimaryLayer.unlinkSubLayer(popoverSecondaryLayer)
            }
        }
        LaunchedEffect(visible, sideBySideActive) {
            if (visible && sideBySideActive) {
                kotlinx.coroutines.delay(36L)
                if (!popoverSecondaryLayer.hasFocusedNode()) {
                    popoverSecondaryLayer.focusFirstItem()
                }
            }
        }
        val glossyGradient = remember(containerColor, palette.cardSurfaceBase, palette.bgBottom) {
            Brush.verticalGradient(
                colors = listOf(
                    androidx.compose.ui.graphics.lerp(containerColor, Color.White, 0.12f),
                    containerColor,
                    palette.bgBottom.copy(alpha = (containerColor.alpha + 0.06f).coerceAtMost(0.92f))
                )
            )
        }
        val glossyRimBrush = remember {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.56f),
                    Color.White.copy(alpha = 0.16f),
                    Color.White.copy(alpha = 0.40f)
                )
            )
        }
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.tvModalSurface(
                onDismiss = onDismiss,
                lockFocusExit = visible,
                modalLayer = popoverPrimaryLayer
            ),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(secondaryGapDp)
        ) {
            // Primary rolled-up popover column + anchored downward pointer caret (translucent glossy crystal).
            Column(
                modifier = Modifier.width(resolvedPrimaryWidthDp),
                horizontalAlignment = Alignment.Start
            ) {
                val popoverShape = RoundedCornerShape(resolvedCornerRadius)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxCardHeightDp)
                        .clip(popoverShape)
                        .background(glossyGradient)
                        .border(
                            width = 0.95.dp,
                            brush = glossyRimBrush,
                            shape = popoverShape
                        )
                        .padding(LocalNexusMetrics.current.gapLg),
                    content = if (secondaryContent != null && secondaryVisible && !canShowSideBySide) {
                        secondaryContent
                    } else {
                        content
                    }
                )

                // Seamless downward pointer triangle linking the rolled-up menu to the trigger button.
                val fillPath = remember { Path() }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(caretHeightDp)
                ) {
                    val halfW = caretWidthDp.toPx() * 0.5f
                    val tipY = size.height
                    val cx = caretCenterInCardPx.coerceIn(halfW + 4f, (size.width - halfW - 4f).coerceAtLeast(halfW + 4f))
                    fillPath.reset()
                    fillPath.moveTo(cx - halfW, 0f)
                    fillPath.lineTo(cx + halfW, 0f)
                    fillPath.lineTo(cx, tipY)
                    fillPath.close()
                    drawPath(path = fillPath, color = containerColor)
                }
            }

            // Optional Side-by-Side Cascading Sub-Panel using the open canvas right beside the primary popover.
            if (sideBySideActive) {
                val secondaryShape = RoundedCornerShape(resolvedCornerRadius)
                Column(
                    modifier = Modifier
                        .padding(bottom = caretHeightDp)
                        .width(resolvedSecondaryWidthDp)
                        .heightIn(max = maxCardHeightDp)
                        .clip(secondaryShape)
                        .background(glossyGradient)
                        .border(
                            width = 0.95.dp,
                            brush = glossyRimBrush,
                            shape = secondaryShape
                        )
                        .tvDpadPaneLayer(
                            layer = popoverSecondaryLayer,
                            isActive = visible,
                            exitLeftToSidebar = false,
                            parentModalLayer = popoverPrimaryLayer,
                            onEdgeOverflow = { dir ->
                                if (dir == TvDpadDirection.LEFT) {
                                    popoverPrimaryLayer.restoreLastOrFirstFocus(forceSelfFocus = true)
                                    true
                                } else {
                                    false
                                }
                            }
                        )
                        .padding(LocalNexusMetrics.current.gapLg),
                    content = secondaryContent!!
                )
            }
        }
    }
}
