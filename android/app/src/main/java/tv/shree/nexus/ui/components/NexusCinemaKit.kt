package tv.shree.nexus.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Unified Cinema Obsidian Command Bar surface shared across all ShreeNexus TV screens
 * (Live TV, Video Player, YourTube, File Manager, ShreeSurf, Settings).
 */
@Composable
fun CinemaCommandBar(
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 15.dp,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 9.dp,
    content: @Composable RowScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val bgBrush = remember(palette) {
        Brush.horizontalGradient(
            listOf(
                palette.cardSurfaceBase.copy(alpha = 0.94f),
                palette.bgMid.copy(alpha = 0.88f),
                palette.cardSurfaceBase.copy(alpha = 0.94f)
            )
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgBrush)
            .border(0.85.dp, palette.glossyBorderBrush(focused = false, selected = false), shape)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

/**
 * Compact obsidian telemetry pill for displaying live Storage, RAM, AdBlock, Stream, or Channel stats
 * inside Cinema headers without eating vertical screen estate.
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
    val shape = remember { RoundedCornerShape(11.dp) }
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.cardSurfaceBase.copy(alpha = 0.84f))
            .border(0.75.dp, palette.glassHairline, shape)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (iconType != null) {
                VectorIcon(iconType, accentColor, Modifier.size(12.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Text(
                text = value,
                color = palette.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                color = palette.textMuted,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                color = accentColor,
                trackColor = Color(0x26FFFFFF),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
            )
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
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (iconType != null) {
                VectorIcon(iconType, palette.accent, Modifier.size(14.dp))
            } else {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(15.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.accent)
                )
            }
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!countBadge.isNullOrBlank()) {
                Text(
                    text = countBadge,
                    color = palette.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
        trailingAction?.invoke()
    }
}

/**
 * Unified Cinema Empty State card with centered obsidian medallion icon, readable copy, and optional CTA.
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
    val shape = remember { RoundedCornerShape(18.dp) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
            .border(0.85.dp, palette.glossyBorderBrush(focused = false, selected = false), shape)
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.accent.copy(alpha = 0.15f))
                .border(0.9.dp, palette.accent.copy(alpha = 0.42f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            VectorIcon(iconType, palette.accent, Modifier.size(22.dp))
        }
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 11.dp) {
                        onAction()
                    }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = actionLabel,
                    color = palette.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Reusable pulsing obsidian shimmer grid for smooth 60fps loading feedback in File Manager & Media Hubs.
 */
@Composable
fun CinemaShimmerGrid(
    columns: Int,
    itemCount: Int,
    cardHeight: Dp,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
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
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        userScrollEnabled = false,
        modifier = modifier
    ) {
        items(itemCount) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.85f))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accent.copy(alpha = 0.14f * pulse))
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.78f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.10f * pulse))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.46f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.07f * pulse))
                    )
                }
            }
        }
    }
}

/**
 * Shared dark obsidian glass surface modifier for all dialogs & drawers so every modal matches the active theme.
 */
fun Modifier.cinemaDialogSurface(
    palette: NexusPalette,
    cornerRadius: Dp = 18.dp,
    borderColor: Color = palette.accent.copy(alpha = 0.50f)
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
        .border(1.1.dp, borderColor, shape)
}
