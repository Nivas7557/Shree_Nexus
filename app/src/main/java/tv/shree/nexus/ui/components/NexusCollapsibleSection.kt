package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

/**
 * Clean, smooth collapsible accordion section for side drawers (Live TV Settings, VPN Panel, etc.).
 * Defaults collapsed showing a compact title + active summary badge, expanding gently on click/OK.
 */
@Composable
fun NexusCollapsibleSection(
    title: String,
    summary: String,
    expanded: Boolean,
    palette: NexusPalette,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(metrics.radiusLg))
            .background(
                if (expanded) Color.White.copy(alpha = 0.048f) else Color.White.copy(alpha = 0.025f)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvGlassFocusable(
                    palette = palette,
                    isSelected = expanded,
                    cornerRadius = metrics.radiusLg,
                    borderlessWhenIdle = true,
                    onClick = onToggle
                )
                .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            Text(
                text = title,
                color = if (expanded) palette.accent else palette.textPrimary,
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    color = if (expanded) palette.accent else palette.textSecondary,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(if (expanded) palette.accent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.07f))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f, 2f, 4f))
                )
            }
            Text(
                text = if (expanded) "\u25B4" else "\u25BE",
                color = if (expanded) palette.accent else palette.textMuted,
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.Bold
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(190)) + fadeIn(animationSpec = tween(150)),
            exit = shrinkVertically(animationSpec = tween(160)) + fadeOut(animationSpec = tween(120))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.gapLg)
                    .padding(top = metrics.gapXs, bottom = metrics.gapLg),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.hairlineWidth)
                        .background(Color.White.copy(alpha = 0.07f))
                )
                Spacer(Modifier.height(metrics.gapXs * 0.5f))
                content()
            }
        }
    }
}
