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

    // Record the overlay host container's window position and dimensions
    fun updateHost(left: Float, top: Float, width: Float, height: Float) {
        if (hostLeftInWindow != left) hostLeftInWindow = left
        if (hostTopInWindow != top) hostTopInWindow = top
        if (hostWidthPx != width) hostWidthPx = width
        if (hostHeightPx != height) hostHeightPx = height
    }

    // Record a trigger button's horizontal center and top edge in window coordinates
    fun updateAnchor(key: String, centerXInWindow: Float, topYInWindow: Float) {
        val prev = anchors[key]
        if (prev == null ||
            kotlin.math.abs(prev.centerXInWindow - centerXInWindow) > 1.5f ||
            kotlin.math.abs(prev.topYInWindow - topYInWindow) > 1.5f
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
 * to the clicked trigger button. Clamps cleanly within screen bounds on phones, tablets, and TVs.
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
    defaultBottomOffsetDp: Dp = 96.dp,
    cornerRadius: Dp = 16.dp,
    containerColor: Color = Color(0xF5071312),
    zIndexOrder: Float = 26f,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val edgeMarginPx = with(density) { 14.dp.toPx() }
    val widthPx = with(density) { width.toPx() }
    val anchorGapPx = with(density) { 8.dp.toPx() }
    val caretHeightDp = 9.dp
    val caretWidthDp = 18.dp
    val topSafeMarginPx = with(density) { 54.dp.toPx() }

    val hostW = registry.hostWidthPx
    val hostH = registry.hostHeightPx
    val relative = registry.resolveRelative(anchorKey)

    // Compute exact horizontal X and bottom offset above the clicked trigger button
    val resolvedWidthPx = if (hostW > 0f) widthPx.coerceAtMost((hostW - edgeMarginPx * 2f).coerceAtLeast(180f)) else widthPx
    val resolvedWidthDp = with(density) { resolvedWidthPx.toDp() }

    val targetCenterX = relative?.first ?: if (hostW > 0f) hostW * defaultHorizontalBias else resolvedWidthPx * 0.5f
    val clampedLeftPx = if (hostW > 0f) {
        (targetCenterX - resolvedWidthPx * 0.5f)
            .coerceIn(edgeMarginPx, (hostW - resolvedWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
    } else {
        edgeMarginPx
    }

    val defaultBottomPx = with(density) { defaultBottomOffsetDp.toPx() }
    val rawBottomPx = if (relative != null && hostH > 0f) {
        (hostH - relative.second + anchorGapPx).coerceAtLeast(with(density) { 52.dp.toPx() })
    } else {
        defaultBottomPx
    }
    // Guarantee enough vertical room for the popover card so it never overflows top of viewport
    val maxBottomPx = if (hostH > 0f) (hostH * 0.42f).coerceAtLeast(defaultBottomPx) else defaultBottomPx
    val bottomOffsetPx = rawBottomPx.coerceAtMost(maxBottomPx)
    val maxCardHeightDp = if (hostH > 0f) {
        with(density) { (hostH - bottomOffsetPx - topSafeMarginPx - caretHeightDp.toPx()).coerceAtLeast(160f).toDp() }
    } else {
        380.dp
    }

    // Position the downward pointer triangle directly above the clicked button's horizontal center
    val caretInsetPx = with(density) { 22.dp.toPx() }
    val caretCenterInCardPx = (targetCenterX - clampedLeftPx)
        .coerceIn(caretInsetPx, (resolvedWidthPx - caretInsetPx).coerceAtLeast(caretInsetPx))

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Bottom
        ) + slideInVertically(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        ) { fullHeight -> fullHeight / 4 } + fadeIn(tween(150)),
        exit = shrinkVertically(
            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Bottom
        ) + slideOutVertically(
            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
        ) { fullHeight -> fullHeight / 4 } + fadeOut(tween(110)),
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
        Column(
            modifier = Modifier.width(resolvedWidthDp),
            horizontalAlignment = Alignment.Start
        ) {
            // Main rolled-up popover card with locked modal focus trap & Back dismissal
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxCardHeightDp)
                    .clip(RoundedCornerShape(cornerRadius))
                    .background(containerColor)
                    .border(0.95.dp, palette.accent.copy(alpha = 0.48f), RoundedCornerShape(cornerRadius))
                    .tvModalSurface(onDismiss = onDismiss, lockFocusExit = true)
                    .padding(LocalNexusMetrics.current.gapMd),
                content = content
            )

            // Crisp glowing downward pointer triangle linking the rolled-up menu to the exact trigger button
            val borderStrokeColor = palette.accent.copy(alpha = 0.55f)
            val fillPath = remember { Path() }
            val edgePath = remember { Path() }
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

                edgePath.reset()
                edgePath.moveTo(cx - halfW, 0f)
                edgePath.lineTo(cx, tipY)
                edgePath.lineTo(cx + halfW, 0f)
                drawPath(
                    path = edgePath,
                    color = borderStrokeColor,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}
