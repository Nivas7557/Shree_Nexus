package tv.shree.nexus.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Unified Cinema Obsidian Command Bar surface shared across all ShreeNexus TV screens
 * (Live TV, Video Player, YourTube, File Manager, ShreeSurf, Settings).
 * Uses borderless layered frosted gradients instead of boxy strokes.
 */
@Composable
fun CinemaCommandBar(
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LocalNexusTokens.current.radiusXl,
    horizontalPadding: Dp = LocalNexusMetrics.current.gapMd,
    verticalPadding: Dp = LocalNexusMetrics.current.gapXs,
    content: @Composable RowScope.() -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    // Frosted smoked-crystal command bar with zero per-widget RenderNode blur overhead (60fps on 1 GB TVs)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
    ) {
        // Cache upper specular glaze Brush per bar dimensions (zero draw-frame allocations)
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(palette.crystalPanelBrush)
                .drawWithCache {
                    val cr = cornerRadius.toPx()
                    val corner = CornerRadius(cr, cr)
                    val sheenH = (size.height * 0.36f).coerceIn(6.dp.toPx(), 18.dp.toPx())
                    val sheenSize = Size(size.width, sheenH)
                    val sheenBrush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                        startY = 0f,
                        endY = sheenH
                    )
                    onDrawBehind {
                        drawRoundRect(
                            brush = sheenBrush,
                            topLeft = Offset.Zero,
                            size = sheenSize,
                            cornerRadius = corner
                        )
                    }
                }
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(width = 0.9.dp, brush = palette.crystalPanelBorderBrush, shape = shape)
        )
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.hairlineWidth)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.42f),
                                palette.secondary.copy(alpha = 0.28f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                content = content
            )
            // Soft luminous aurora horizon fade along bottom edge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.hairlineWidth)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                palette.accent.copy(alpha = 0.32f),
                                palette.secondary.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Borderless floating capsule tab pill with animated glow indicator bar underneath.
 * Replaces legacy rectangular bordered tabs across ShreeSurf, Live TV, YourTube, and ShreeVPN.
 */
@Composable
fun CinemaFloatingTabPill(
    label: String,
    isSelected: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    leadingIcon: String? = null,
    countBadge: String? = null,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }

    // Animate underline indicator via GPU scaleX State so focus moves cause zero layout/recomposition
    val maxIndicatorWidth = metrics.scaledDp(30f, 22f, 38f)
    val indicatorScaleXState = animateFloatAsState(
        targetValue = when {
            isFocused -> 1.0f
            isSelected -> 0.74f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 540f),
        label = "floatingTabIndicator"
    )
    val labelColor = when {
        isFocused -> Color.White
        isSelected -> palette.accent
        else -> palette.textSecondary
    }

    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = tokens.radiusPill,
                borderlessWhenIdle = !isSelected,
                onFocusStateChanged = { isFocused = it },
                onClick = onClick
            )
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(3f, 2f, 4f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
        ) {
            if (leadingIcon != null) {
                VectorIcon(
                    type = leadingIcon,
                    tint = if (isFocused) Color.White else if (isSelected) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconXs)
                )
            }
            Text(
                text = label,
                color = labelColor,
                fontFamily = NexusBodyFont,
                fontSize = metrics.labelSp,
                fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!countBadge.isNullOrBlank()) {
                Text(
                    text = countBadge,
                    color = if (isFocused) Color.White.copy(alpha = 0.88f) else palette.textMuted,
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
        // Luminous floating accent pill indicator scaled cleanly in GPU layer
        Box(
            modifier = Modifier
                .width(maxIndicatorWidth)
                .height(metrics.scaledDp(2.5f, 2f, 3.5f))
                .graphicsLayer { scaleX = indicatorScaleXState.value }
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        if (isFocused) listOf(Color.White, palette.accent) else listOf(palette.accent, palette.secondary)
                    )
                )
        )
    }
}

/**
 * Compact borderless obsidian telemetry capsule for displaying live Storage, RAM, AdBlock, Stream, or Channel stats.
 */
@Composable
fun CinemaTelemetryPill(
    label: String,
    value: String,
    accentColor: Color,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    iconType: String? = null,
    progress: Float? = null
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val shape = remember(tokens.radiusLg) { RoundedCornerShape(tokens.radiusLg) }
    Box(modifier = modifier.clip(shape)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            accentColor.copy(alpha = 0.20f),
                            palette.cardSurfaceBase.copy(alpha = 0.76f),
                            palette.bgBottom.copy(alpha = 0.84f)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(0.85.dp, palette.crystalPanelBorderBrush, shape)
        )
        Column(
            modifier = Modifier.padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
            verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(3f, 2f, 4.5f))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                if (iconType != null) {
                    VectorIcon(iconType, accentColor, Modifier.size(metrics.iconXs))
                } else {
                    Box(
                        modifier = Modifier
                            .size(metrics.statusDotSize)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
                Text(
                    text = value,
                    color = palette.textPrimary,
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = label,
                    color = palette.textSecondary,
                    fontFamily = NexusBodyFont,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = accentColor,
                    trackColor = Color(0x32FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.progressBarHeight)
                        .clip(RoundedCornerShape(tokens.radiusSm))
                )
            }
        }
    }
}

/**
 * Consistent Cinema Section Header with title, live count badge pill, and optional trailing action.
 */
@Composable
fun CinemaSectionHeader(
    title: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    countBadge: String? = null,
    iconType: String? = null,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            if (iconType != null) {
                VectorIcon(iconType, palette.accent, Modifier.size(metrics.iconSm))
            } else {
                Box(
                    modifier = Modifier
                        .width(metrics.scaledDp(3.5f, 2.5f, 4.5f))
                        .height(metrics.iconSm)
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(Brush.verticalGradient(listOf(palette.accent, palette.secondary)))
                )
            }
            Text(
                text = title,
                color = palette.textPrimary,
                fontFamily = NexusDisplayFont,
                fontSize = metrics.headingSp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(shadow = crystalHeadingShadow(palette.accent)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!countBadge.isNullOrBlank()) {
                Text(
                    text = countBadge,
                    color = palette.accent,
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(palette.accent.copy(alpha = 0.16f))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f, 1.5f, 3f))
                )
            }
        }
        trailingAction?.invoke()
    }
}

/**
 * Unified Cinema Empty State card with radial aura medallion, borderless frosted backdrop, and optional CTA.
 */
@Composable
fun CinemaEmptyStateCard(
    iconType: String,
    title: String,
    subtitle: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val shape = remember(tokens.radiusXl) { RoundedCornerShape(tokens.radiusXl) }
    CrystalFrostedTextPlate(
        palette = palette,
        modifier = modifier.fillMaxWidth(),
        cornerRadius = tokens.radiusXl,
        blurRadius = 14.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.scaledDp(28f, 20f, 36f), vertical = metrics.scaledDp(32f, 22f, 40f)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.scaledDp(54f, 42f, 64f))
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(palette.accent.copy(alpha = 0.28f), palette.secondary.copy(alpha = 0.10f))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(iconType, palette.accent, Modifier.size(metrics.iconMd))
            }
            Text(
                text = title,
                color = palette.textPrimary,
                fontFamily = NexusDisplayFont,
                fontSize = metrics.titleSp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(shadow = crystalHeadingShadow(palette.accent)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontFamily = NexusBodyFont,
                fontSize = metrics.bodySp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(Modifier.height(metrics.gapXs))
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusPill) {
                            onAction()
                        }
                        .padding(horizontal = metrics.gapLg, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Text(
                        text = actionLabel,
                        color = palette.accent,
                        fontFamily = NexusBodyFont,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Reusable pulsing borderless obsidian shimmer grid for smooth 60fps loading feedback in File Manager & Media Hubs.
 */
@Composable
fun CinemaShimmerGrid(
    columns: Int,
    itemCount: Int,
    cardHeight: Dp,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val isLiteCrystal = LocalCrystalQualityMode.current == tv.shree.nexus.model.CrystalQualityMode.LITE
    val pulse = if (isLiteCrystal) {
        0.52f
    } else {
        val transition = rememberInfiniteTransition(label = "cinema_shimmer_grid")
        val animatedPulse by transition.animateFloat(
            initialValue = 0.30f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "cinema_shimmer_pulse"
        )
        animatedPulse
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceAtLeast(1)),
        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
        userScrollEnabled = false,
        modifier = modifier
    ) {
        items(itemCount) {
            val itemShape = RoundedCornerShape(tokens.radiusLg)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .clip(itemShape)
                    .background(palette.crystalPanelBrush)
                    .border(0.75.dp, palette.crystalPanelBorderBrush, itemShape)
                    .padding(metrics.gapMd),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(palette.accent.copy(alpha = 0.16f * pulse))
                )
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .height(metrics.scaledDp(11f, 8f, 14f))
                            .clip(RoundedCornerShape(tokens.radiusSm))
                            .background(Color.White.copy(alpha = 0.14f * pulse))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.46f)
                            .height(metrics.scaledDp(8f, 6f, 11f))
                            .clip(RoundedCornerShape(tokens.radiusSm))
                            .background(Color.White.copy(alpha = 0.10f * pulse))
                    )
                }
            }
        }
    }
}

/**
 * Shared translucent crystal glass surface modifier for all dialogs & drawers so ambient aurora glow
 * transmits softly through crisp smoked-quartz glass with an upper specular glaze and Fresnel rim.
 */
fun Modifier.cinemaDialogSurface(
    palette: NexusPalette,
    cornerRadius: Dp,
    borderColor: Color = palette.glassHairline
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val topAlpha = if (palette.oledBlackMode) 0.84f else 0.78f
    val midAlpha = if (palette.oledBlackMode) 0.87f else 0.81f
    val bottomAlpha = if (palette.oledBlackMode) 0.90f else 0.85f
    val modalBg = Brush.linearGradient(
        colors = listOf(
            androidx.compose.ui.graphics.lerp(palette.cardSurfaceBase, Color.White, 0.11f).copy(alpha = topAlpha),
            palette.cardSurfaceBase.copy(alpha = midAlpha),
            palette.bgBottom.copy(alpha = bottomAlpha)
        )
    )
    val sheenAlpha = if (palette.oledBlackMode) 0.09f else 0.15f
    val rimBrush = if (borderColor == palette.danger || borderColor.alpha > 0.01f && borderColor != palette.glassHairline) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.48f),
                borderColor.copy(alpha = borderColor.alpha.coerceIn(0.32f, 0.76f)),
                Color.White.copy(alpha = 0.36f)
            )
        )
    } else {
        palette.crystalPanelBorderBrush
    }
    return this
        .clip(shape)
        .background(modalBg)
        .drawWithCache {
            val cr = cornerRadius.toPx()
            val corner = CornerRadius(cr, cr)
            val sheenH = (size.height * 0.22f).coerceIn(14.dp.toPx(), 42.dp.toPx())
            val sheenBrush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                startY = 0f,
                endY = sheenH
            )
            val insetPx = 1.4.dp.toPx()
            val innerCr = (cr - insetPx).coerceAtLeast(2f)
            val innerCorner = CornerRadius(innerCr, innerCr)
            val bevelStroke = Stroke(width = 0.65.dp.toPx())
            val bevelBrush = Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (palette.oledBlackMode) 0.14f else 0.22f),
                    Color.Transparent,
                    palette.secondary.copy(alpha = 0.12f),
                    Color.White.copy(alpha = 0.14f)
                )
            )
            onDrawBehind {
                drawRoundRect(
                    brush = sheenBrush,
                    topLeft = Offset.Zero,
                    size = Size(size.width, sheenH),
                    cornerRadius = corner
                )
                if (size.width > insetPx * 4f && size.height > insetPx * 4f) {
                    drawRoundRect(
                        brush = bevelBrush,
                        topLeft = Offset(insetPx, insetPx),
                        size = Size(size.width - insetPx * 2f, size.height - insetPx * 2f),
                        cornerRadius = innerCorner,
                        style = bevelStroke
                    )
                }
            }
        }
        .then(
            if (borderColor.alpha > 0.01f) {
                Modifier.border(0.95.dp, rimBrush, shape)
            } else {
                Modifier
            }
        )
}
