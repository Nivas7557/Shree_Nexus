package tv.shree.nexus.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 12.dp, edgeTreatment = BlurredEdgeTreatment(shape))
    } else {
        Modifier
    }
    // Frosted smoked-crystal command bar with dedicated blurred backdrop layer + diagonal Fresnel specular edge
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(blurMod)
                .background(palette.crystalPanelBrush)
                .drawBehind {
                    val cr = cornerRadius.toPx()
                    val sheenH = (size.height * 0.36f).coerceIn(6.dp.toPx(), 18.dp.toPx())
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                            startY = 0f,
                            endY = sheenH
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, sheenH),
                        cornerRadius = CornerRadius(cr, cr)
                    )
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

    // Smoothly animate underline pill width when selected or D-Pad focused
    val indicatorWidth by animateDpAsState(
        targetValue = when {
            isFocused -> metrics.scaledDp(30f, 22f, 38f)
            isSelected -> metrics.scaledDp(22f, 16f, 28f)
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 380f),
        label = "floatingTabIndicator"
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            isFocused -> Color.White
            isSelected -> palette.accent
            else -> palette.textSecondary
        },
        animationSpec = tween(160),
        label = "floatingTabText"
    )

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
        // Luminous floating accent pill indicator beneath active/focused tab
        Box(
            modifier = Modifier
                .width(indicatorWidth)
                .height(metrics.scaledDp(2.5f, 2f, 3.5f))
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
    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 10.dp, edgeTreatment = BlurredEdgeTreatment(shape))
    } else {
        Modifier
    }
    Box(modifier = modifier.clip(shape)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(blurMod)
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
    val transition = rememberInfiniteTransition(label = "cinema_shimmer_grid")
    val pulse by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cinema_shimmer_pulse"
    )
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
 * Shared smoked-crystal glass surface modifier for all dialogs & drawers so every modal displays
 * a crisp Fresnel rim while keeping modal typography high-contrast and effortless to read.
 */
fun Modifier.cinemaDialogSurface(
    palette: NexusPalette,
    cornerRadius: Dp,
    borderColor: Color = palette.glassHairline
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val modalBg = Brush.linearGradient(
        colors = listOf(
            androidx.compose.ui.graphics.lerp(palette.cardSurfaceBase, Color.White, 0.08f).copy(alpha = 0.94f),
            palette.cardSurfaceBase.copy(alpha = 0.96f),
            palette.bgBottom.copy(alpha = 0.97f)
        )
    )
    val rimBrush = if (borderColor == palette.danger || borderColor.alpha > 0.01f && borderColor != palette.glassHairline) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.44f),
                borderColor.copy(alpha = borderColor.alpha.coerceIn(0.28f, 0.72f)),
                Color.White.copy(alpha = 0.34f)
            )
        )
    } else {
        palette.crystalPanelBorderBrush
    }
    return this
        .clip(shape)
        .background(modalBg)
        .then(
            if (borderColor.alpha > 0.01f) {
                Modifier.border(0.95.dp, rimBrush, shape)
            } else {
                Modifier
            }
        )
}
